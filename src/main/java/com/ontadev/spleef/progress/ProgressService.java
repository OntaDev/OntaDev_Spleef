package com.ontadev.spleef.progress;

import com.google.gson.Gson;
import com.ontadev.libs.ioc.annotation.lifecycle.PostConstruct;
import com.ontadev.libs.ioc.annotation.stereotype.Service;
import com.ontadev.libs.util.AsyncThreadExecutor;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bukkit.plugin.java.JavaPlugin;

@Service
@RequiredArgsConstructor
public class ProgressService implements AutoCloseable {
    private final MatchProgressRepository repository;
    private final JavaPlugin plugin;

    private final Gson gson = new Gson();
    private final ExecutorService queue = Executors.newSingleThreadExecutor();
    private final AsyncThreadExecutor executor = new AsyncThreadExecutor(queue);

    private final Set<String> recorded = new HashSet<>();
    private volatile Map<UUID, Integer> ratings = Map.of();
    private volatile Map<UUID, Stats> statistics = Map.of();
    private volatile boolean ready;
    private String season;
    private Logger logger;

    @PostConstruct
    private void load() {
        season = plugin.getConfig().getString("season", "default");
        logger = plugin.getLogger();

        executor.submit(() -> {
            List<MatchProgressEntry> entries = repository.findAll();

            Map<UUID, Integer> loadedRatings = new HashMap<>();
            Map<UUID, Stats> loadedStats = new HashMap<>();
            for (MatchProgressEntry entry : entries) {
                Changes changes = gson.fromJson(entry.data(), Changes.class);
                apply(changes, season, loadedRatings, loadedStats);
                recorded.add(entry.id());
            }

            ratings = Map.copyOf(loadedRatings);
            statistics = Map.copyOf(loadedStats);
            ready = true;
            return null;
        }).whenComplete((ignored, failure) -> logFailure("Не удалось загрузить прогресс Spleef", failure));
    }

    public boolean ready() {
        return ready;
    }

    public int get(UUID player) {
        return ratings.getOrDefault(player, 1000);
    }

    public Map<UUID, Integer> standings() {
        return ratings;
    }

    public Stats stats(UUID player) {
        return statistics.getOrDefault(player, Stats.EMPTY);
    }

    public CompletableFuture<Map<UUID, RatingChange>> record(UUID match, Map<UUID, String> sides, String winner,
                                           Map<UUID, Integer> snow, boolean ranked) {
        return executor.submit(() -> {
            if (!ready) {
                throw new IllegalStateException("Данные Spleef не загружены");
            }

            String id = match.toString();
            if (recorded.contains(id)) {
                return Map.<UUID, RatingChange>of();
            }

            Changes changes = new Changes();
            sides.forEach((player, side) -> {
                boolean won = winner != null && winner.equals(side);
                changes.statistics.put(player, new Stats(won ? 1 : 0,
                        !won && winner != null ? 1 : 0, snow.getOrDefault(player, 0)));
            });

            Map<UUID, RatingChange> ratingChange = Map.of();
            if (ranked) {
                Iterator<UUID> players = sides.keySet().iterator();
                UUID a = players.next(), b = players.next();
                int beforeA = get(a), beforeB = get(b);
                double score = winner == null ? .5 : winner.equals(sides.get(a)) ? 1 : 0;
                int delta = (int) Math.round(32 * (score - 1 / (1 + Math.pow(10, (beforeB - beforeA) / 400.0))));

                changes.ratings.put(season, Map.of(a, delta, b, -delta));
                ratingChange = Map.of(a, new RatingChange(beforeA, beforeA + delta), b, new RatingChange(beforeB, beforeB - delta));
            }

            repository.save(new MatchProgressEntry(id, gson.toJson(changes)));
            recorded.add(id);

            Map<UUID, Integer> updatedRatings = new HashMap<>(ratings);
            Map<UUID, Stats> updatedStats = new HashMap<>(statistics);
            apply(changes, season, updatedRatings, updatedStats);
            ratings = Map.copyOf(updatedRatings);
            statistics = Map.copyOf(updatedStats);

            return ratingChange;
        }).whenComplete((ignored, failure) -> logFailure("Не удалось записать результат матча " + match, failure));
    }

    private static void apply(Changes changes, String season, Map<UUID, Integer> ratings, Map<UUID, Stats> statistics) {
        changes.ratings.getOrDefault(season, Map.of()).forEach((player, delta) ->
                ratings.compute(player, (id, value) -> (value == null ? 1000 : value) + delta));

        changes.statistics.forEach((player, stats) -> statistics.merge(player, stats, Stats::plus));
    }

    private void logFailure(String message, Throwable failure) {
        if (failure != null) {
            logger.log(Level.SEVERE, message, failure);
        }
    }

    @Override
    public void close() {
        queue.shutdown();

        try {
            if (!queue.awaitTermination(3, TimeUnit.SECONDS)) {
                logger.warning("Запись результатов продолжается после остановки Spleef.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    static final class Changes {
        final Map<String, Map<UUID, Integer>> ratings = new HashMap<>();
        final Map<UUID, Stats> statistics = new HashMap<>();
    }

    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    public static final class RatingChange {
        public final int before;
        public final int after;
    }

    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    public static final class Stats {
        static final Stats EMPTY = new Stats(0, 0, 0);
        public final long wins, losses, snow;

        Stats plus(Stats other) {
            return new Stats(wins + other.wins, losses + other.losses, snow + other.snow);
        }
    }
}
