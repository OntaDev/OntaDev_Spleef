package com.ontadev.spleef.game;

import com.ontadev.libs.ioc.annotation.lifecycle.PostConstruct;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.multiverse.pool.WorldLease;
import com.ontadev.libs.util.MainThreadExecutor;
import com.ontadev.spleef.arena.Arena;
import com.ontadev.spleef.arena.ArenaCatalog;
import com.ontadev.spleef.arena.ArenaKits;
import com.ontadev.spleef.arena.ArenaLayout;
import com.ontadev.spleef.player.PlayerSessions;
import com.ontadev.spleef.progress.ProgressService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

@Component
@RequiredArgsConstructor
public final class MatchService {
    private final ArenaCatalog catalog;
    private final PlayerSessions sessions;
    private final ArenaKits kits;
    private final BlockCracks cracks;
    private final CelebrationSettings celebration;
    private final MainThreadExecutor mainThread;
    private final JavaPlugin plugin;
    private final ProgressService ratings;
    private final MatchMessages messages;
    private final Map<UUID, Match> players = new HashMap<>();
    private final Map<World, Match> matches = new HashMap<>();
    private final Set<UUID> ratingPending = new HashSet<>();

    @PostConstruct
    private void scheduleTicks() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    private void tick() {
        for (Match match : new ArrayList<>(matches.values())) {
            match.step();
        }
    }

    public void stop() {
        for (Match match : new ArrayList<>(matches.values())) {
            match.stop();
        }
    }

    public boolean awaitingRating(UUID player) {
        return ratingPending.contains(player);
    }

    public boolean hasMatch(UUID player) {
        return players.containsKey(player);
    }

    public boolean hasMatch(Arena arena) {
        return matches.values().stream().anyMatch(match -> match.arena() == arena);
    }

    public boolean startMatch(Arena arena, ArenaLayout layout, WorldLease lease, List<Matchmaking.Entry> roster) {
        String mode = roster.get(0).mode;
        MatchRules rules = MatchRules.read(arena, plugin.getConfig().getConfigurationSection("modes." + mode),
                celebration.seconds());

        Match match = new Match(this, sessions, kits, messages, arena, layout, lease, mode, rules, cracks);
        matches.put(match.world(), match);
        List<UUID> playerIds = roster.stream().map(entry -> entry.player).collect(Collectors.toList());
        for (UUID playerId : playerIds) {
            players.put(playerId, match);
        }

        try {
            match.stage(playerIds);
            return true;
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Запуск матча " + match.id(), failure);
            for (UUID playerId : playerIds) {
                Player player = Bukkit.getPlayer(playerId);
                if (player != null) {
                    player.sendMessage("Не удалось запустить матч: " + failure.getMessage());
                }
            }
            match.finish(null, false);
            return false;
        }
    }

    void finished(Match match, String winner, boolean started) {
        matches.remove(match.world(), match);
        players.values().removeIf(value -> value == match);
        catalog.retire(match.arena());

        if (!started) {
            return;
        }

        boolean ranked = match.isRanked();
        Map<UUID, String> orderedSides = Collections.unmodifiableMap(new LinkedHashMap<>(match.roster()));
        Map<UUID, Integer> snowBroken = match.snowBrokenSnapshot();

        if (ranked) {
            ratingPending.addAll(orderedSides.keySet());
        }

        ratings.record(match.id(), orderedSides, winner, snowBroken, ranked)
                .whenCompleteAsync((change, error) -> {
                    if (!plugin.isEnabled()) {
                        return;
                    }

                    ratingPending.removeAll(orderedSides.keySet());
                    showResult(match, orderedSides, snowBroken, winner, error == null ? change : Map.of());
                }, mainThread);
    }

    private void showResult(Match match, Map<UUID, String> sides, Map<UUID, Integer> snowBroken,
                            String winner, Map<UUID, ProgressService.RatingChange> changes) {
        String winners = match.winnerNames(winner);
        String arenaId = match.arena().id;
        String arenaName = catalog.displayName(arenaId);

        for (Map.Entry<UUID, String> entry : sides.entrySet()) {
            UUID id = entry.getKey();
            Player player = Bukkit.getPlayer(id);
            if (player == null) {
                continue;
            }

            MatchResult.Outcome outcome = winner == null ? MatchResult.Outcome.DRAW
                    : winner.equals(entry.getValue()) ? MatchResult.Outcome.WIN : MatchResult.Outcome.LOSS;
            MatchResult result = new MatchResult(outcome, match.placementOf(id), snowBroken.getOrDefault(id, 0), changes.get(id));
            player.sendMessage(result.message(messages.settings(), match.mode(), arenaId, arenaName, winners));
        }
    }

    public Match matchIn(World world) {
        return matches.get(world);
    }

    public Match matchFor(UUID player) {
        return players.get(player);
    }

}
