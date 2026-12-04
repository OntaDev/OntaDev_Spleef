package com.ontadev.spleef.arena;

import com.ontadev.libs.ioc.Provider;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.multiverse.model.BlockPosition;
import com.ontadev.libs.multiverse.model.CuboidRegion;
import com.ontadev.libs.util.AsyncThreadExecutor;
import com.ontadev.libs.util.MainThreadExecutor;
import com.ontadev.spleef.arena.ArenaEditor.Editor;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

@Component
@RequiredArgsConstructor
public final class ArenaPublisher {
    private final ArenaCatalog catalog;
    private final MainThreadExecutor mainThread;
    private final AsyncThreadExecutor asyncThread;
    private final JavaPlugin plugin;
    private final Provider<ArenaEditor> editorSession;

    void saveMap(Player player) {
        Editor editor = editorSession.get().editorHere(player);
        if (editor == null || editor.saving || catalog.loading(editor.arena.id)) {
            return;
        }

        Arena arena = editor.arena;
        if (catalog.find(arena.id) != arena || editor.first == null || editor.second == null) {
            player.sendMessage("Откройте актуальную редакцию арены и отметьте два угла.");
            return;
        }

        CuboidRegion selection = new CuboidRegion(editor.first, editor.second);
        World world = player.getWorld();
        if (selection.getVolume() > MapCapture.MAX_BLOCKS || selection.getMin().getY() < 0
                || selection.getMax().getY() >= world.getMaxHeight()
                || !selection.contains(arena.floor.getMin()) || !selection.contains(arena.floor.getMax())) {
            player.sendMessage("Выделение должно включать всю площадку, начинаться на Y ≥ 0 и содержать до "
                    + MapCapture.MAX_BLOCKS + " блоков.");
            return;
        }

        try {
            for (ArenaLayout layout : arena.layouts.values()) {
                SpawnValidator.validate(arena, layout, editor.draft, world);
            }
            for (ArenaSpawn spawn : editor.draft.values()) {
                Location point = spawn.at(arena, world);
                int x = point.getBlockX(), y = point.getBlockY(), z = point.getBlockZ();
                if (!selection.contains(x, y - 1, z) || !selection.contains(x, y + 1, z)) {
                    throw new IllegalArgumentException("Выделение должно включать спавны, опору и пространство над ними.");
                }
            }

            ConfigurationSection definitions = catalog.readArenaCatalog();
            ConfigurationSection original = definitions == null ? null : definitions.getConfigurationSection(arena.id);
            if (original == null || !ArenaConfig.matches(arena, original)) {
                throw new IllegalStateException("Настройки арены изменились. Перезагрузите арену и откройте редактор снова.");
            }

            String filename = "arena-maps/" + UUID.randomUUID() + ".schem";
            Arena published = mapRevision(arena, editor, selection.getMin(), original, filename);
            int dataVersion = Bukkit.getUnsafe().getDataVersion();
            MapCapture capture = new MapCapture(selection);

            editor.saving = true;
            player.sendMessage("Сохраняю выделенную область…");

            new BukkitRunnable() {
                @Override
                public void run() {
                    if (editorSession.get().session(player.getUniqueId()) != editor) {
                        cancel();
                        return;
                    }

                    try {
                        if (!capture.readBatch(world)) {
                            return;
                        }
                        cancel();
                        writeMap(player, editor, published, original, capture, dataVersion);
                    } catch (RuntimeException failure) {
                        cancel();
                        editor.saving = false;
                        player.sendMessage(failure.getMessage());
                    }
                }
            }.runTaskTimer(plugin, 1, 1);
        } catch (Exception failure) {
            player.sendMessage(failure.getMessage());
        }
    }

    private Arena mapRevision(Arena arena, Editor editor, BlockPosition min, ConfigurationSection definition,
                              String filename) {
        int dx = arena.offset.getX() - min.getX();
        int dy = arena.offset.getY() - min.getY();
        int dz = arena.offset.getZ() - min.getZ();

        definition.set("schematic", filename);
        definition.set("generated", null);
        definition.set("revision", arena.revision + 1);

        definition.set("offset.x", min.getX());
        definition.set("offset.y", min.getY());
        definition.set("offset.z", min.getZ());

        definition.set("floor.min-x", arena.floor.getMin().getX() - min.getX());
        definition.set("floor.max-x", arena.floor.getMax().getX() - min.getX());
        definition.set("floor.min-z", arena.floor.getMin().getZ() - min.getZ());
        definition.set("floor.max-z", arena.floor.getMax().getZ() - min.getZ());
        definition.set("floor.y", arena.floor.getMin().getY() - min.getY());
        definition.set("eliminate-y", arena.eliminateY - min.getY());

        editor.draft.forEach((slot, point) -> {
            String key = "spawns." + slot + ".";
            definition.set(key + "x", point.x + dx);
            definition.set(key + "y", point.y + dy);
            definition.set(key + "z", point.z + dz);
            definition.set(key + "yaw", point.yaw);
            definition.set(key + "pitch", point.pitch);
        });
        return ArenaConfig.read(arena.id, definition);
    }

    private void writeMap(Player player, Editor editor, Arena published, ConfigurationSection definition,
                          MapCapture capture, int dataVersion) {
        UUID owner = player.getUniqueId();
        Path destination = catalog.path(published);

        CompletableFuture.runAsync(() -> {
            try {
                capture.write(destination, dataVersion);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }, asyncThread).whenCompleteAsync((ignored, error) -> {
            if (!plugin.isEnabled()) {
                return;
            }

            editor.saving = false;
            if (error != null) {
                catalog.tell(owner, "Не удалось записать карту: " + error.getCause().getMessage());
                return;
            }

            if (catalog.find(published.id) != editor.arena || catalog.loading(published.id)) {
                catalog.tell(owner, "Ревизия арены изменилась во время сохранения. Откройте редактор снова.");
                return;
            }

            catalog.prepare(published, editor.arena, true, owner, () -> {
                commitMap(editor.arena, definition);
                if (editorSession.get().session(owner) == editor) {
                    editorSession.get().closeEditor(player);
                }
                plugin.getLogger().info(player.getName() + " сохранил карту " + published.id + " ревизии " + published.revision);
                catalog.tell(owner, "Карта сохранена. Новые матчи получат ревизию " + published.revision + ".");
            });
        }, mainThread);
    }

    void rename(Arena arena, String name) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(file);
            if (!config.isConfigurationSection("arenas." + arena.id)) {
                throw new IllegalStateException("Арена больше не описана в config.yml.");
            }

            String namePath = ArenaCatalog.namePath(arena.id);
            config.set(namePath, name);
            saveConfig(config, file);

            plugin.getConfig().set(namePath, name);
        } catch (IOException | InvalidConfigurationException failure) {
            throw new IllegalStateException("Не удалось сохранить название арены.", failure);
        }
    }

    private void commitMap(Arena previous, ConfigurationSection definition) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(file);
            String key = "arenas." + previous.id;
            ConfigurationSection current = config.getConfigurationSection(key);
            if (current == null || !ArenaConfig.matches(previous, current)) {
                throw new IllegalStateException("Настройки арены изменились во время сохранения.");
            }

            config.set(key, null);
            ConfigurationSection target = config.createSection(key);
            definition.getValues(true).forEach((name, value) -> {
                if (!(value instanceof ConfigurationSection)) {
                    target.set(name, value);
                }
            });

            saveConfig(config, file);
            plugin.reloadConfig();
        } catch (IOException | InvalidConfigurationException failure) {
            throw new IllegalStateException("Не удалось сохранить config.yml", failure);
        }
    }

    private void saveConfig(YamlConfiguration config, File file) throws IOException {
        Path temporary = Files.createTempFile(plugin.getDataFolder().toPath(), "spleef-config-", ".tmp");
        try {
            config.save(temporary.toFile());
            Files.move(temporary, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException failure) {
                plugin.getLogger().log(Level.WARNING, "Не удалось удалить временный конфиг", failure);
            }
        }
    }

    void publish(Player player) {
        Editor editor = editorSession.get().session(player.getUniqueId());
        if (!player.hasPermission("spleef.admin") || editor == null || editor.world == null
                || catalog.find(editor.arena.id) != editor.arena) {
            player.sendMessage("Откройте редактор актуальной ревизии.");
            return;
        }
        if (editor.blocksChanged || editor.saving) {
            player.sendMessage("Сохраните изменения блоков кнопкой «Сохранить карту».");
            return;
        }

        Arena arena = editor.arena;
        if (catalog.loading(arena.id)) {
            player.sendMessage("Дождитесь окончания загрузки арены.");
            return;
        }

        try {
            plugin.reloadConfig();
            ConfigurationSection config = plugin.getConfig().getConfigurationSection("arenas." + arena.id);
            if (config == null || !ArenaConfig.matches(arena, config)) {
                player.sendMessage("Настройки арены изменились на диске. Перезагрузите арену перед публикацией.");
                return;
            }

            for (ArenaLayout layout : arena.layouts.values()) {
                SpawnValidator.validate(editor.arena, layout, editor.draft, editor.world.requireWorld());
            }

            editor.draft.forEach((slot, point) -> config.set("spawns." + slot,
                    Map.of("x", point.x, "y", point.y, "z", point.z, "yaw", point.yaw, "pitch", point.pitch)));
            config.set("revision", arena.revision + 1);

            // Bukkit разворачивает карты в секции после чтения YAML.
            plugin.saveConfig();
            plugin.reloadConfig();

            Arena published = ArenaConfig.read(arena.id, Objects.requireNonNull(plugin.getConfig().getConfigurationSection("arenas." + arena.id)));
            if (published.enabled) {
                catalog.prepare(published, arena, false, player.getUniqueId());
            } else {
                catalog.replace(published);
                catalog.retire(arena);
            }

            plugin.getLogger().info(player.getName() + " опубликовал " + arena.id + " ревизию " + published.revision);
            editorSession.get().closeEditor(player);
        } catch (RuntimeException error) {
            player.sendMessage(error.getMessage());
        }
    }

}
