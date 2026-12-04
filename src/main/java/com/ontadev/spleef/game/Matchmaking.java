package com.ontadev.spleef.game;

import com.ontadev.libs.ioc.Provider;
import com.ontadev.libs.ioc.annotation.lifecycle.PostConstruct;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.multiverse.pool.WorldPool;
import com.ontadev.libs.util.MainThreadExecutor;
import com.ontadev.spleef.arena.Arena;
import com.ontadev.spleef.arena.ArenaCatalog;
import com.ontadev.spleef.arena.ArenaEditor;
import com.ontadev.spleef.arena.ArenaLayout;
import com.ontadev.spleef.menu.MenuService;
import com.ontadev.spleef.progress.ProgressService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.LongSummaryStatistics;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

@Component
public final class Matchmaking {
    public static final List<String> MODES = List.of("duel", "ffa", "teams", "one-vs-many", "ranked");

    private final MatchService matches;
    private final Provider<ArenaEditor> editor;
    private final Provider<MenuService> menus;
    private final MainThreadExecutor mainThread;
    private final JavaPlugin plugin;
    private final ArenaCatalog catalog;
    private final ProgressService ratings;
    private final RosterSelector rosterSelector;

    private final Map<UUID, Entry> queue = new LinkedHashMap<>();
    private final Map<UUID, Entry> reserved = new HashMap<>();
    private final Map<UUID, String> modes = new HashMap<>();
    private final Map<UUID, String> selectedArena = new HashMap<>();

    private final Map<UUID, UUID> partyLeaders = new HashMap<>();
    private final Map<UUID, UUID> partyInvitations = new HashMap<>();
    private final Map<String, LongSummaryStatistics> waitTimes = new LinkedHashMap<>();

    @PostConstruct
    private void scheduleMatchmaking() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::matchmake, 10, 10);
    }

    public Matchmaking(MatchService matches, Provider<ArenaEditor> editor, Provider<MenuService> menus,
                       MainThreadExecutor mainThread, JavaPlugin plugin, ArenaCatalog catalog, ProgressService ratings) {
        this.matches = matches;
        this.editor = editor;
        this.menus = menus;
        this.mainThread = mainThread;
        this.plugin = plugin;
        this.catalog = catalog;
        this.ratings = ratings;

        rosterSelector = new RosterSelector(ratings::get);
    }

    public boolean isSearching(UUID player) {
        return activeSearch(player) != null;
    }

    public Entry activeSearch(UUID player) {
        Entry reservation = reserved.get(player);
        return reservation != null ? reservation : queue.get(player);
    }

    public Entry waiting(UUID player) {
        return queue.get(player);
    }

    public Entry reservation(UUID player) {
        return reserved.get(player);
    }

    public Collection<Entry> waiting() {
        return Collections.unmodifiableCollection(queue.values());
    }

    public String mode(Player player) {
        return modes.getOrDefault(player.getUniqueId(), "duel");
    }

    public String preferredArena(UUID player) {
        return selectedArena.get(player);
    }

    public void selectMode(UUID player, String mode) {
        modes.put(player, mode);
        selectedArena.remove(player);
    }

    public void reportWaitTimes() {
        waitTimes.forEach((mode, values) -> plugin.getLogger().info(String.format(Locale.ROOT,
                "Очередь %s, игроков %d, среднее ожидание %.1f с, максимум %.1f с",
                mode, values.getCount(), values.getAverage() / 1000, values.getMax() / 1000.0)));
    }

    public void join(Player player, String mode, String arena) {
        UUID id = player.getUniqueId();
        if (!MODES.contains(mode) || (arena != null && catalog.find(arena) == null)) {
            player.sendMessage("Неизвестный режим или арена.");
            return;
        }
        if (!canQueue(id)) {
            player.sendMessage("Завершите текущую сессию Spleef.");
            return;
        }

        Entry previous = activeSearch(id);
        if (previous != null && previous.mode.equals(mode) && Objects.equals(previous.arena, arena)) {
            menus.get().open(player, "search");
            return;
        }
        if (reserved.containsKey(id)) {
            player.sendMessage("Матч уже найден. Отмените текущий поиск, чтобы сменить режим или арену.");
            return;
        }

        boolean available = catalog.all().stream().filter(map -> map.enabled)
                .filter(map -> arena == null || arena.equals(map.id))
                .flatMap(map -> map.layouts.values().stream()).anyMatch(layout -> fits(layout, mode));
        if (!available || ("ranked".equals(mode) && !ratings.ready())) {
            player.sendMessage("Для этого режима пока нет доступной арены или рейтинг загружается.");
            return;
        }

        UUID leader = partyLeaders.get(id);
        List<UUID> members = new ArrayList<>();
        members.add(id);
        if (leader != null && (mode.equals("teams") || mode.equals("one-vs-many"))) {
            if (!leader.equals(id)) {
                player.sendMessage("Поставить группу в очередь может её лидер.");
                return;
            }
            for (Map.Entry<UUID, UUID> membership : partyLeaders.entrySet()) {
                if (membership.getValue().equals(id) && !membership.getKey().equals(id)) {
                    members.add(membership.getKey());
                }
            }
        }

        if (members.size() > 1 && catalog.all().stream().filter(map -> map.enabled)
                .filter(map -> arena == null || arena.equals(map.id)).flatMap(map -> map.layouts.values().stream())
                .noneMatch(layout -> fits(layout, mode) && layout.sides.values().stream()
                        .anyMatch(side -> side.size() == members.size()))) {
            player.sendMessage("Для группы такого размера нет подходящей стороны.");
            return;
        }
        for (UUID member : members) {
            if (Bukkit.getPlayer(member) == null || !canQueue(member)) {
                player.sendMessage("Все участники группы должны быть онлайн и свободны.");
                return;
            }
            if (reserved.containsKey(member)) {
                player.sendMessage("Одному из участников группы уже подбирается мир для матча.");
                return;
            }
        }

        members.forEach(this::cancel);
        long now = System.currentTimeMillis();
        UUID group = members.size() > 1 ? UUID.randomUUID() : null;
        for (UUID member : members) {
            modes.put(member, mode);
            if (arena == null) {
                selectedArena.remove(member);
            } else {
                selectedArena.put(member, arena);
            }

            queue.put(member, new Entry(member, mode, arena, now, group, members.size()));
            menus.get().open(Bukkit.getPlayer(member), "search");
        }
    }

    public static boolean fits(ArenaLayout layout, String mode) {
        return layout.mode.equals("ranked".equals(mode) ? "duel" : mode);
    }

    private void matchmake() {
        long now = System.currentTimeMillis();
        List<Entry> waiting = new ArrayList<>(queue.values());
        waiting.sort(Comparator.comparingLong(entry -> entry.since));

        for (Entry first : waiting) {
            if (queue.get(first.player) != first) {
                continue;
            }

            List<Candidate> options = new ArrayList<>();
            for (Arena arena : catalog.all()) {
                WorldPool pool = catalog.pool(arena);
                if (pool == null || !arena.enabled || (first.arena != null && !first.arena.equals(arena.id))) {
                    continue;
                }
                if (pool.getStats().getWaiting() > 0) {
                    continue;
                }

                for (ArenaLayout layout : arena.layouts.values()) {
                    if (!fits(layout, first.mode) || !arena.spawns.keySet().containsAll(layout.slots())) {
                        continue;
                    }
                    List<Entry> roster = rosterSelector.roster(first, waiting, queue, arena, layout, now);
                    if (roster.size() == layout.players) {
                        options.add(new Candidate(arena, layout, pool, roster));
                    }
                }
            }

            if (options.isEmpty()) {
                continue;
            }

            boolean ready = options.stream().anyMatch(option -> option.pool.getStats().getReady() > 0);
            if (ready) {
                options.removeIf(option -> option.pool.getStats().getReady() == 0);
            }
            reserve(options.get(ThreadLocalRandom.current().nextInt(options.size())));
        }
    }

    private void reserve(Candidate candidate) {
        for (Entry entry : candidate.roster) {
            queue.remove(entry.player);
            reserved.put(entry.player, entry);
        }

        candidate.pool.acquire(Duration.ofSeconds(30)).whenCompleteAsync((lease, error) -> {
            if (!plugin.isEnabled()) {
                return;
            }

            boolean valid = error == null && catalog.find(candidate.arena.id) == candidate.arena;
            for (Entry entry : candidate.roster) {
                Player player = Bukkit.getPlayer(entry.player);
                valid &= reserved.get(entry.player) == entry && player != null && player.isOnline();
            }

            for (Entry entry : candidate.roster) {
                if (reserved.remove(entry.player, entry) && !valid && Bukkit.getPlayer(entry.player) != null) {
                    queue.put(entry.player, entry);
                }
            }

            if (!valid) {
                if (lease != null) {
                    lease.release();
                }
                return;
            }

            if (matches.startMatch(candidate.arena, candidate.layout, lease, candidate.roster)) {
                long now = System.currentTimeMillis();
                for (Entry entry : candidate.roster) {
                    waitTimes.computeIfAbsent(entry.mode, key -> new LongSummaryStatistics()).accept(now - entry.since);
                }
            }
        }, mainThread);
    }

    private boolean canQueue(UUID player) {
        return !matches.hasMatch(player) && !editor.get().isEditing(player) && !matches.awaitingRating(player);
    }

    public boolean cancelSearch(UUID player, String searchId) {
        Entry entry = activeSearch(player);
        if (entry == null || !entry.getSearchId().toString().equals(searchId)) {
            return false;
        }

        cancel(player);
        return true;
    }

    public void cancel(UUID player) {
        Entry entry = queue.remove(player);
        if (entry == null) {
            entry = reserved.remove(player);
        }

        if (entry != null && entry.group != null) {
            UUID group = entry.group;
            queue.values().removeIf(member -> group.equals(member.group));
            reserved.values().removeIf(member -> group.equals(member.group));
        }
    }

    public boolean party(Player player, String[] args) {
        UUID id = player.getUniqueId();
        if (args.length == 2 && args[1].equals("leave")) {
            leaveParty(id);
            player.sendMessage("Вы вышли из группы.");
            return true;
        }

        if (args.length == 2 && args[1].equals("accept")) {
            UUID leader = partyInvitations.remove(id);
            if (leader == null || Bukkit.getPlayer(leader) == null || partyLeaders.containsKey(id)
                    || !leader.equals(partyLeaders.get(leader))) {
                player.sendMessage("Действующего приглашения нет.");
                return true;
            }

            cancel(id);
            cancel(leader);
            partyLeaders.put(id, leader);

            player.sendMessage("Вы присоединились к группе.");
            return true;
        }

        if (args.length == 3 && args[1].equals("invite")) {
            Player target = Bukkit.getPlayerExact(args[2]);
            if (target == null || target.equals(player) || partyLeaders.containsKey(target.getUniqueId())
                    || !id.equals(partyLeaders.getOrDefault(id, id))) {
                player.sendMessage("Этого игрока сейчас нельзя пригласить.");
                return true;
            }

            partyLeaders.put(id, id);
            partyInvitations.put(target.getUniqueId(), id);

            target.sendMessage(player.getName() + " приглашает вас в группу Spleef. /spleef party accept");
            player.sendMessage("Приглашение отправлено.");
            return true;
        }

        return false;
    }

    public void leaveParty(UUID id) {
        UUID leader = partyLeaders.remove(id);
        if (leader != null) {
            cancel(leader);
            if (id.equals(leader)) {
                partyLeaders.values().removeIf(id::equals);
            }
        }

        partyInvitations.remove(id);
        partyInvitations.values().removeIf(id::equals);
    }

    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    public static final class Entry {
        @Getter
        private final UUID searchId = UUID.randomUUID();


        public final UUID player;
        public final String mode, arena;
        public final long since;
        final UUID group;
        final int size;
    }

    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class Candidate {
        final Arena arena;
        final ArenaLayout layout;
        final WorldPool pool;
        final List<Entry> roster;
    }

}
