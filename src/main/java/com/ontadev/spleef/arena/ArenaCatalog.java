package com.ontadev.spleef.arena;

import com.ontadev.libs.ioc.Provider;
import com.ontadev.libs.ioc.annotation.lifecycle.PostConstruct;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.multiverse.model.BlockPosition;
import com.ontadev.libs.multiverse.model.CuboidRegion;
import com.ontadev.libs.multiverse.model.WorldSettings;
import com.ontadev.libs.multiverse.pool.WorldPool;
import com.ontadev.libs.multiverse.pool.WorldPoolService;
import com.ontadev.libs.multiverse.pool.WorldPoolSettings;
import com.ontadev.libs.multiverse.reset.RegionSnapshot;
import com.ontadev.libs.multiverse.reset.ResetPlan;
import com.ontadev.libs.multiverse.schematic.Schematic;
import com.ontadev.libs.multiverse.schematic.SchematicService;
import com.ontadev.libs.util.AsyncThreadExecutor;
import com.ontadev.libs.util.MainThreadExecutor;
import com.ontadev.spleef.game.MatchService;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

@Component
@RequiredArgsConstructor
public final class ArenaCatalog {
    private final Provider<ArenaEditor> editor;
    private final Provider<MatchService> matches;
    private final MainThreadExecutor mainThread;
    private final AsyncThreadExecutor asyncThread;
    private final JavaPlugin plugin;
    private final WorldPoolService poolService;
    private final SchematicService schematics;

    private final Map<String, Arena> arenas = new LinkedHashMap<>();
    private final Map<Arena, WorldPool> pools = new HashMap<>();
    private final Map<Arena, Schematic> activeSchematics = new HashMap<>();
    private final Set<String> loadingArenas = new HashSet<>();
    private final Map<String, String> arenaErrors = new HashMap<>();

    public Arena find(String id) {
        return arenas.get(id);
    }

    public String displayName(String id) {
        String name = plugin.getConfig().getString(namePath(id));
        return name == null || name.isBlank() ? id : name;
    }

    static String namePath(String id) {
        return "arena-names." + id;
    }

    public Collection<Arena> all() {
        return Collections.unmodifiableCollection(arenas.values());
    }

    public Set<String> ids() {
        return Collections.unmodifiableSet(arenas.keySet());
    }

    public WorldPool pool(Arena arena) {
        return pools.get(arena);
    }

    public String error(String id) {
        return arenaErrors.get(id);
    }

    void replace(Arena arena) {
        arenas.put(arena.id, arena);
    }

    @PostConstruct
    private void load() {
        ConfigurationSection catalog = plugin.getConfig().getConfigurationSection("arenas");

        if (catalog != null) {
            for (String id : catalog.getKeys(false)) {
                ConfigurationSection config = catalog.getConfigurationSection(id);
                try {
                    Arena arena = ArenaConfig.read(id, Objects.requireNonNull(config));
                    arenas.put(id, arena);

                    if (config.getBoolean("enabled", true)) {
                        prepare(arena);
                    }
                } catch (RuntimeException error) {
                    plugin.getLogger().log(Level.WARNING, "Некорректная арена " + id, error);
                }
            }
        }
    }

    Path path(Arena arena) {
        Path directory = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
        Path file = directory.resolve(arena.schematic).normalize();

        if (!file.startsWith(directory)) {
            throw new IllegalArgumentException("Путь к схеме выходит за каталог плагина");
        }
        return file;
    }

    WorldSettings settings(Arena arena, Schematic schematic) {
        WorldSettings.WorldSettingsBuilder builder = WorldSettings.builder().name("spleef_" + UUID.randomUUID().toString().replace("-", ""))
                .schematic(schematic).offset(arena.offset)
                .gameRules(Map.of(GameRule.DO_MOB_SPAWNING, false, GameRule.DO_FIRE_TICK, false,
                        GameRule.DO_WEATHER_CYCLE, false, GameRule.DO_DAYLIGHT_CYCLE, false,
                        GameRule.RANDOM_TICK_SPEED, 0));

        if (arena.schematic == null) {
            builder.generator(new LavaArenaGenerator(arena)).preloadRegion(arena.matchFloor());
        }
        return builder.build();
    }

    private void prepare(Arena arena) {
        prepare(arena, arena, false, null);
    }

    public boolean loading(String id) {
        return loadingArenas.contains(id);
    }

    public void hotload(Player player, String id) {
        if (!player.hasPermission("spleef.admin")) {
            return;
        }

        try {
            ConfigurationSection catalog = readArenaCatalog();
            ConfigurationSection section = catalog == null ? null : catalog.getConfigurationSection(id);
            if (section == null) {
                player.sendMessage("Арена не описана в config.yml: " + id);
                return;
            }

            hotload(player, id, section);
        } catch (Exception failure) {
            player.sendMessage("Не удалось прочитать config.yml: " + failure.getMessage());
        }
    }

    public void hotloadAll(Player player) {
        if (!player.hasPermission("spleef.admin")) {
            return;
        }

        try {
            ConfigurationSection catalog = readArenaCatalog();
            if (catalog == null || catalog.getKeys(false).isEmpty()) {
                player.sendMessage("В config.yml нет арен.");
                return;
            }

            for (String id : catalog.getKeys(false)) {
                ConfigurationSection section = catalog.getConfigurationSection(id);
                if (section != null) {
                    hotload(player, id, section);
                }
            }
        } catch (Exception failure) {
            player.sendMessage("Не удалось прочитать config.yml: " + failure.getMessage());
        }
    }

    ConfigurationSection readArenaCatalog() throws IOException,
            InvalidConfigurationException {
        YamlConfiguration file =
                new YamlConfiguration();
        file.load(new File(plugin.getDataFolder(), "config.yml"));
        return file.getConfigurationSection("arenas");
    }

    private void hotload(Player player, String id, ConfigurationSection section) {
        try {
            Arena replacement = ArenaConfig.read(id, section);
            if (loading(id)) {
                player.sendMessage("Арена " + id + " уже загружается.");
                return;
            }

            if (!replacement.enabled) {
                Arena old = arenas.put(id, replacement);
                arenaErrors.remove(id);
                if (old != null) {
                    retire(old);
                }
                player.sendMessage("Арена " + id + " выключена.");
                return;
            }

            prepare(replacement, arenas.get(id), true, player.getUniqueId());
        } catch (RuntimeException failure) {
            arenaErrors.put(id, String.valueOf(failure.getMessage()));
            player.sendMessage("Не удалось прочитать арену " + id + ": " + failure.getMessage());
        }
    }

    void prepare(Arena arena, Arena expected, boolean reload, UUID requester) {
        prepare(arena, expected, reload, requester, null);
    }

    void prepare(Arena arena, Arena expected, boolean reload, UUID requester, Runnable commit) {
        if (!loadingArenas.add(arena.id)) {
            tell(requester, "Арена " + arena.id + " уже загружается.");
            return;
        }

        arenaErrors.remove(arena.id);
        tell(requester, "Подготовка арены " + arena.id + "…");

        Schematic pinned = activeSchematics.get(expected);
        CompletableFuture<Schematic> source = schematic(arena, reload, pinned);
        source
                .thenApplyAsync(schematic -> new PreparedArena(schematic, floorSnapshot(arena, schematic)), asyncThread)
                .whenCompleteAsync((prepared, error) -> {
                    if (!plugin.isEnabled()) {
                        return;
                    }
                    if (error != null) {
                        preparationFailed(arena, requester, error);
                        return;
                    }
                    if (arenas.get(arena.id) != expected) {
                        loadingArenas.remove(arena.id);
                        tell(requester, "Настройки арены изменились во время загрузки. Повторите операцию.");
                        return;
                    }

                    WorldPool pool = poolService.create(plugin, WorldPoolSettings.builder()
                            .id("spleef-" + UUID.randomUUID()).minReady(1).maxWorlds(1)
                            .worldFactory(index -> settings(arena, prepared.schematic))
                            .resetPlan(ResetPlan.builder().region(prepared.floor).build())
                            .build());

                    pool.acquire(Duration.ofSeconds(30)).whenCompleteAsync((lease, failure) -> {
                        if (!plugin.isEnabled()) {
                            return;
                        }
                        if (failure != null) {
                            poolService.delete(plugin, pool.getId());
                            preparationFailed(arena, requester, failure);
                            return;
                        }

                        boolean valid = arenas.get(arena.id) == expected;
                        try {
                            if (valid && reload) {
                                for (ArenaLayout layout : arena.layouts.values()) {
                                    if (arena.spawns.keySet().containsAll(layout.slots())) {
                                        SpawnValidator.validate(arena, layout, arena.spawns, lease.getWorld());
                                    }
                                }
                            }

                            if (valid && commit != null) {
                                commit.run();
                            }
                        } catch (RuntimeException invalid) {
                            lease.discard();
                            poolService.delete(plugin, pool.getId());
                            preparationFailed(arena, requester, invalid);
                            return;
                        }

                        loadingArenas.remove(arena.id);
                        lease.release();
                        if (!valid) {
                            poolService.delete(plugin, pool.getId());
                            tell(requester, "Настройки арены изменились во время загрузки. Повторите операцию.");
                            return;
                        }

                        arenas.put(arena.id, arena);
                        activeSchematics.put(arena, prepared.schematic);
                        pools.put(arena, pool);

                        if (expected != null && expected != arena) {
                            retire(expected);
                        }
                        tell(requester, "Арена " + arena.id + " загружена.");
                    }, mainThread);
                }, mainThread);
    }

    private void preparationFailed(Arena arena, UUID requester, Throwable failure) {
        loadingArenas.remove(arena.id);
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause() : failure;

        arenaErrors.put(arena.id, String.valueOf(cause.getMessage()));
        plugin.getLogger().log(Level.WARNING, "Подготовка арены " + arena.id, cause);
        tell(requester, "Не удалось загрузить " + arena.id + ": " + cause.getMessage());
    }

    void tell(UUID id, String message) {
        Player player = id == null ? null : Bukkit.getPlayer(id);
        if (player != null) {
            player.sendMessage(message);
        }
    }

    CompletableFuture<Schematic> editorSchematic(Arena arena) {
        return schematic(arena, false, activeSchematics.get(arena));
    }

    private CompletableFuture<Schematic> schematic(Arena arena, boolean reload, Schematic pinned) {
        if (arena.schematic == null || (!reload && pinned != null)) {
            return CompletableFuture.completedFuture(arena.schematic == null ? null : pinned);
        }

        try {
            Path file = path(arena);
            return reload ? schematics.reload(file) : schematics.load(file);
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private boolean mayCreateArena(Player player, String id) {
        if (!player.hasPermission("spleef.admin")) {
            return false;
        }
        if (matches.get().hasMatch(player.getUniqueId())) {
            player.sendMessage("Сначала выйдите из матча.");
            return false;
        }
        if (!id.matches("[a-z0-9_-]{1,32}")) {
            player.sendMessage("Имя арены: до 32 символов из a–z, 0–9, _ и -.");
            return false;
        }

        plugin.reloadConfig();
        if (arenas.containsKey(id) || plugin.getConfig().contains("arenas." + id) || loading(id)) {
            player.sendMessage("Арена с таким именем уже существует.");
            return false;
        }
        return true;
    }

    public void createArena(Player player, String id, int width, int length) {
        if (width < 7 || length < 7 || width > 64 || length > 64) {
            player.sendMessage("Ширина и длина должны быть от 7 до 64 блоков.");
            return;
        }
        if (!mayCreateArena(player, id)) {
            return;
        }

        String key = "arenas." + id;
        int middle = length / 2;
        plugin.getConfig().createSection(key, Map.of(
                "generated", true, "eliminate-y", -4, "materials", List.of("SNOW_BLOCK"),
                "description", List.of("Снежная площадка над лавой.", "Ломайте снег под ногами соперника."),
                "floor", Map.of("min-x", 0, "max-x", width - 1, "min-z", 0, "max-z", length - 1, "y", 0),
                "layouts", Map.of("duel-2", Map.of("mode", "duel", "players", 2,
                        "spawns", Map.of("alpha", List.of("a"), "bravo", List.of("b")))),
                "spawns", Map.of("a", Map.of("x", 2.5, "y", 1, "z", middle + .5, "yaw", -90),
                        "b", Map.of("x", width - 2.5, "y", 1, "z", middle + .5, "yaw", 90))));

        openNewArena(player, id);
    }

    public void createStandardArena(Player player, String id) {
        if (!mayCreateArena(player, id)) {
            return;
        }

        String filename = "arena-maps/" + UUID.randomUUID() + ".schem";
        Path destination = plugin.getDataFolder().toPath().resolve(filename);
        try (Reader reader = new InputStreamReader(
                    Objects.requireNonNull(plugin.getResource("arena-templates/standard.yml")),
                    StandardCharsets.UTF_8);
             InputStream source = Objects.requireNonNull(plugin.getResource("arena-templates/standard.schem"))) {
            YamlConfiguration template =
                    new YamlConfiguration();
            template.load(reader);
            template.set("schematic", filename);
            Arena arena = ArenaConfig.read(id, template);

            Files.createDirectories(destination.getParent());
            Files.copy(source, destination);

            ConfigurationSection section = plugin.getConfig().createSection("arenas." + id);
            template.getValues(true).forEach((key, value) -> {
                if (!(value instanceof ConfigurationSection)) {
                    section.set(key, value);
                }
            });

            openNewArena(player, arena.id);
        } catch (Exception failure) {
            plugin.getLogger().log(Level.WARNING, "Не удалось создать арену из стандартной карты", failure);
            player.sendMessage("Не удалось создать арену из стандартной карты.");
        }
    }

    private void openNewArena(Player player, String id) {
        plugin.saveConfig();
        plugin.reloadConfig();

        Arena arena = ArenaConfig.read(id, Objects.requireNonNull(plugin.getConfig().getConfigurationSection("arenas." + id)));
        arenas.put(id, arena);
        prepare(arena);

        editor.get().edit(player, id, arena.layouts.keySet().iterator().next());
    }

    public void createPreset(Player player) {
        String id;
        do {
            id = "lava-" + UUID.randomUUID().toString().substring(0, 8);
        } while (arenas.containsKey(id));
        createStandardArena(player, id);
    }

    public int readyCopies(Arena arena) {
        WorldPool pool = pools.get(arena);
        return arena.enabled && pool != null ? pool.getStats().getReady() : 0;
    }

    private RegionSnapshot floorSnapshot(Arena arena, Schematic schematic) {
        CuboidRegion matchFloor = arena.matchFloor();
        int[] blocks = new int[Math.multiplyExact(matchFloor.getWidth(), matchFloor.getLength())];
        if (schematic == null) {
            Material material = arena.materials.iterator().next();
            int width = matchFloor.getWidth();
            int length = matchFloor.getLength();
            for (int z = 0; z < length; z++) {
                for (int x = 0; x < width; x++) {
                    if (x == 0 || x == width - 1 || z == 0 || z == length - 1) {
                        blocks[z * width + x] = 1;
                    }
                }
            }
            return new RegionSnapshot(matchFloor, List.of(material.getKey().toString(), "minecraft:air"), blocks);
        }

        BlockPosition min = arena.floor.getMin(), max = arena.floor.getMax();
        BlockPosition low = new BlockPosition(min.getX() - arena.offset.getX(), min.getY() - arena.offset.getY(),
                min.getZ() - arena.offset.getZ());
        BlockPosition high = new BlockPosition(max.getX() - arena.offset.getX(), max.getY() - arena.offset.getY(),
                max.getZ() - arena.offset.getZ());
        if (!schematic.getBounds().contains(low) || !schematic.getBounds().contains(high)) {
            throw new IllegalArgumentException("Площадка выходит за границы схемы");
        }

        List<String> palette = new ArrayList<>(schematic.getPalette());
        int air = palette.indexOf("minecraft:air");
        if (air < 0) {
            air = palette.size();
            palette.add("minecraft:air");
        }

        int index = 0;
        for (int z = low.getZ() - 1; z <= high.getZ() + 1; z++) {
            for (int x = low.getX() - 1; x <= high.getX() + 1; x++) {
                BlockPosition point = new BlockPosition(x, low.getY(), z);
                blocks[index++] = schematic.getBounds().contains(point)
                        ? schematic.getPaletteIndex(x, low.getY(), z) : air;
            }
        }

        return new RegionSnapshot(matchFloor, palette, blocks);
    }

    @RequiredArgsConstructor
    private static final class PreparedArena {
        final Schematic schematic;
        final RegionSnapshot floor;
    }

    public void retire(Arena arena) {
        if (arenas.get(arena.id) == arena || matches.get().hasMatch(arena)) {
            return;
        }

        WorldPool pool = pools.remove(arena);
        activeSchematics.remove(arena);

        if (pool != null) {
            poolService.delete(plugin, pool.getId());
        }
    }

}
