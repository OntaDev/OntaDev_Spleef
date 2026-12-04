package com.ontadev.spleef.game;

import com.ontadev.libs.message.Message;
import com.ontadev.libs.message.Placeholders;
import com.ontadev.libs.multiverse.pool.WorldLease;
import com.ontadev.spleef.arena.Arena;
import com.ontadev.spleef.arena.ArenaKits;
import com.ontadev.spleef.arena.ArenaLayout;
import com.ontadev.spleef.arena.SpawnValidator;
import com.ontadev.spleef.player.PlayerSessions;
import com.ontadev.spleef.player.PlayerState;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.Accessors;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;

@Accessors(fluent = true)
public final class Match {
    private static final int TICKS_PER_SECOND = 20;
    private static final int COUNTDOWN_TICKS = 100;
    private static final Message COUNTDOWN_FORFEIT_WIN =
            new Message("<gold>Техническая победа: соперник отключился до старта.");

    @Getter(AccessLevel.PACKAGE)
    private final UUID id = UUID.randomUUID();

    private final MatchService matches;
    private final PlayerSessions sessions;
    private final ArenaKits kits;
    private final MatchMessages messages;

    @Getter(AccessLevel.PACKAGE)
    private final Arena arena;
    private final ArenaLayout layout;
    private final WorldLease lease;
    @Getter(AccessLevel.PACKAGE)
    private final World world;
    @Getter(AccessLevel.PACKAGE)
    private final String mode;

    private final Map<UUID, String> sideByPlayer = new LinkedHashMap<>();
    private final Map<UUID, PlayerState> savedPlayerStates = new LinkedHashMap<>();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private final Set<UUID> pendingEliminations = new HashSet<>();
    private final Set<UUID> countdownDisconnects = new HashSet<>();
    private final Map<UUID, Integer> placements = new HashMap<>();
    private final Map<UUID, Integer> snowBroken = new HashMap<>();

    private final Set<Firework> fireworks = new HashSet<>();
    private final BossBar bossBar;
    private final MatchRules rules;
    private final ShrinkingFloor floor;

    private String winningSide;
    private int elapsedCelebrationTicks = -1;
    private int matchTick = -COUNTDOWN_TICKS;
    private boolean finished;

    Match(MatchService matches, PlayerSessions sessions, ArenaKits kits, MatchMessages messages,
          Arena arena, ArenaLayout layout, WorldLease lease, String mode, MatchRules rules, BlockCracks cracks) {
        this.matches = matches;
        this.sessions = sessions;
        this.kits = kits;
        this.messages = messages;

        this.arena = arena;
        this.layout = layout;
        this.lease = lease;
        this.mode = mode;

        world = lease.getWorld();
        this.rules = rules;

        floor = new ShrinkingFloor(world, arena, rules, cracks);
        bossBar = Bukkit.createBossBar("Spleef", BarColor.BLUE, BarStyle.SOLID);
    }

    boolean isRanked() {
        return mode.equals("ranked");
    }

    boolean isCountingDown() {
        return matchTick < 0;
    }

    Integer placementOf(UUID playerId) {
        return mode.equals("ffa") ? placements.get(playerId) : null;
    }

    Map<UUID, Integer> snowBrokenSnapshot() {
        return Map.copyOf(snowBroken);
    }

    Map<UUID, String> roster() {
        return Collections.unmodifiableMap(sideByPlayer);
    }

    void stage(List<UUID> playerIds) {
        SpawnValidator.validate(arena, layout, arena.spawns, world);
        floor.prepareBorder();

        // Matchmaking передаёт игроков в порядке сторон и их слотов спавна.
        Iterator<UUID> roster = playerIds.iterator();
        for (Map.Entry<String, List<String>> side : layout.sides.entrySet()) {
            String sideId = side.getKey();

            for (String spawnSlot : side.getValue()) {
                preparePlayer(roster.next(), sideId, spawnSlot);
            }
        }
    }

    private void preparePlayer(UUID playerId, String sideId, String spawnSlot) {
        Player player = Objects.requireNonNull(Bukkit.getPlayer(playerId));

        player.closeInventory();
        savedPlayerStates.put(playerId, sessions.backupInventory(player));
        sideByPlayer.put(playerId, sideId);

        if (!player.teleport(arena.spawns.get(spawnSlot).at(arena, world))) {
            throw new IllegalStateException("Телепортация отменена");
        }

        alive.add(playerId);

        int inventorySize = player.getInventory().getContents().length;
        player.getInventory().setContents(kits.forSide(arena, mode, sideId, inventorySize));

        player.setGameMode(GameMode.SURVIVAL);
        player.setAllowFlight(false);
        player.setFireTicks(0);
        player.setFoodLevel(20);
        player.getInventory().setHeldItemSlot(0);

        bossBar.addPlayer(player);
    }

    void step() {
        if (finished) {
            return;
        }

        if (elapsedCelebrationTicks >= 0) {
            celebrate();
            return;
        }

        markEliminatedPlayers();
        if (isCountingDown() && !pendingEliminations.isEmpty()) {
            finishInterruptedCountdown();
            return;
        }

        if (matchTick <= 0 && matchTick % TICKS_PER_SECOND == 0) {
            showCountdownTitle();
        }

        if (isCountingDown()) {
            matchTick++;
            return;
        }

        processEliminations();

        Set<String> remainingSides = findRemainingSides();
        if (remainingSides.size() <= 1 || matchTick >= rules.duration * TICKS_PER_SECOND) {
            conclude(remainingSides.size() == 1 ? remainingSides.iterator().next() : null);
            return;
        }

        if (matchTick % TICKS_PER_SECOND == 0) {
            updateTimeDisplay();
        }

        floor.advance(matchTick, bossBar.getPlayers());
        matchTick++;
    }

    void recordCountdownDisconnect(UUID playerId) {
        if (!finished && isRanked() && isCountingDown() && alive.contains(playerId)) {
            countdownDisconnects.add(playerId);
        }
    }

    private void finishInterruptedCountdown() {
        if (!isRanked() || Bukkit.isStopping() || alive.size() != 2 || pendingEliminations.size() != 1
                || !countdownDisconnects.containsAll(pendingEliminations)) {
            finish(null, false);
            return;
        }

        alive.removeAll(pendingEliminations);
        UUID winnerId = alive.iterator().next();
        Player winner = Bukkit.getPlayer(winnerId);
        if (winner == null || !winner.isOnline()) {
            finish(null, false);
            return;
        }

        winner.sendMessage(COUNTDOWN_FORFEIT_WIN.getFirstComponentParsed());
        finish(sideByPlayer.get(winnerId), true);
    }

    private void showCountdownTitle() {
        int seconds = -matchTick / TICKS_PER_SECOND;
        for (Player player : bossBar.getPlayers()) {
            String side = sideByPlayer.get(player.getUniqueId());
            player.showTitle(messages.countdownTitle(seconds, side));
        }
    }

    private Set<String> findRemainingSides() {
        Set<String> remainingSides = new HashSet<>();
        for (UUID uuid : alive) {
            remainingSides.add(sideByPlayer.get(uuid));
        }
        return remainingSides;
    }

    private void markEliminatedPlayers() {
        for (UUID uuid : alive) {
            Player player = Bukkit.getPlayer(uuid);
            if (shouldEliminate(player)) {
                pendingEliminations.add(uuid);
            }
        }
    }

    private boolean shouldEliminate(Player player) {
        return player == null
                || player.getWorld() != world
                || player.getLocation().getY() < arena.eliminateY
                || player.getLocation().getBlock().getType() == Material.LAVA;
    }

    private void processEliminations() {
        int place = alive.size();
        for (UUID uuid : pendingEliminations) {
            if (alive.remove(uuid)) {
                placements.put(uuid, place);
            }

            Player player = Bukkit.getPlayer(uuid);
            if (player != null && savedPlayerStates.containsKey(uuid) && player.getWorld() == world) {
                MatchParticles.smoke(player.getLocation().add(0, .35, 0), 8);
                player.setGameMode(GameMode.SPECTATOR);
                player.setFireTicks(0);
                player.teleport(arena.spawns.get(layout.slots().get(0)).at(arena, world).add(0, 4, 0));
            }
        }

        pendingEliminations.clear();
    }

    private void updateTimeDisplay() {
        int left = rules.duration - matchTick / TICKS_PER_SECOND;
        bossBar.setTitle("До конца матча " + left + " с");
        bossBar.setProgress((double) left / rules.duration);

        Component actionBar;
        if (!floor.canShrink()) {
            actionBar = new Message("<#FF7830>Минимальный <#FFAE42>размер арены").getFirstComponentParsed();
        } else if (floor.removingRing()) {
            actionBar = new Message("<#FFAD36>Площадка <#FF5722>сужается").getFirstComponentParsed();
        } else {
            int until = floor.secondsUntilShrink(matchTick);
            actionBar = new Message("<#FF6B21>До сужения <#FFB347><seconds> <#FF7830>с")
                    .getFirstComponentParsed(Placeholders.of("seconds", Integer.toString(until)));
        }

        for (Player player : bossBar.getPlayers()) {
            player.sendActionBar(actionBar);
        }
    }

    private void conclude(String winner) {
        floor.clearWarning(bossBar.getPlayers());
        winningSide = winner;
        for (UUID uuid : alive) {
            placements.put(uuid, 1);
        }

        if (winner == null || rules.celebrationTicks == 0 || bossBar.getPlayers().isEmpty()) {
            finish(winner, true);
            return;
        }

        String winners = winnerNames(winner);
        elapsedCelebrationTicks = 0;
        for (Player player : bossBar.getPlayers()) {
            boolean won = winner.equals(sideByPlayer.get(player.getUniqueId()));
            player.sendTitle(won ? ChatColor.GOLD + "Победа!" : ChatColor.RED + "Поражение",
                    winners, 5, 35, 10);
            if (player.getWorld() == world) {
                player.setGameMode(GameMode.SPECTATOR);
            }
        }

        bossBar.setColor(BarColor.YELLOW);
        celebrate();
    }

    String winnerNames(String winner) {
        return sideByPlayer.entrySet().stream().filter(entry -> entry.getValue().equals(winner))
                .map(entry -> Bukkit.getOfflinePlayer(entry.getKey()).getName())
                .filter(Objects::nonNull).collect(Collectors.joining(", "));
    }

    private void celebrate() {
        if (elapsedCelebrationTicks >= rules.celebrationTicks || bossBar.getPlayers().isEmpty()) {
            finish(winningSide, true);
            return;
        }

        if (elapsedCelebrationTicks % TICKS_PER_SECOND == 0) {
            int remaining = rules.celebrationTicks - elapsedCelebrationTicks;
            bossBar.setTitle("Возвращение через " + (remaining + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND + " с");
            bossBar.setProgress((double) remaining / rules.celebrationTicks);

            fireworks.removeIf(firework -> !firework.isValid());
            for (Player player : bossBar.getPlayers()) {
                UUID id = player.getUniqueId();
                if (player.getWorld() == world && alive.contains(id) && winningSide.equals(sideByPlayer.get(id))) {
                    launchFirework(player);
                }
            }
        }

        elapsedCelebrationTicks++;
    }

    private void launchFirework(Player winner) {
        Location position = winner.getLocation().add(0, 1, 0);
        Firework firework = world.spawn(position, Firework.class, entity -> {
            FireworkMeta meta = entity.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL)
                    .withColor(Color.AQUA, Color.YELLOW).withFade(Color.WHITE).trail(true).build());
            meta.setPower(0);
            entity.setFireworkMeta(meta);
        });
        fireworks.add(firework);
    }

    void stop() {
        finish(winningSide, elapsedCelebrationTicks >= 0);
    }

    void countSnow(Player player) {
        snowBroken.merge(player.getUniqueId(), 1, Integer::sum);
    }

    boolean canBreak(Player player, Block block) {
        UUID id = player.getUniqueId();
        return matchTick >= 0 && elapsedCelebrationTicks < 0 && !finished
                && alive.contains(id) && !pendingEliminations.contains(id) && floor.canBreak(block);
    }

    public void leave(Player player) {
        leave(player, true);
    }

    void leave(Player player, boolean returnToLobby) {
        if (finished) {
            return;
        }

        UUID uuid = player.getUniqueId();
        if (alive.contains(uuid)) {
            pendingEliminations.add(uuid);
        }
        bossBar.removePlayer(player);
        PlayerState state = savedPlayerStates.remove(uuid);
        if (state == null) {
            return;
        }

        if (returnToLobby) {
            sessions.restore(player, state, world);
        } else {
            sessions.restoreInventory(player, state);
        }
    }

    void finish(String winner, boolean started) {
        if (finished) {
            return;
        }

        finished = true;

        floor.clearWarning(bossBar.getPlayers());
        fireworks.forEach(Firework::remove);
        fireworks.clear();
        bossBar.removeAll();

        for (UUID uuid : alive) {
            placements.put(uuid, 1);
        }

        boolean clean = true;
        for (Map.Entry<UUID, PlayerState> entry : savedPlayerStates.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                clean &= sessions.restore(player, entry.getValue(), world);
            }
        }

        matches.finished(this, winner, started);

        if (clean && world.getPlayers().isEmpty()) {
            lease.release();
        } else {
            lease.discard();
        }
    }

}
