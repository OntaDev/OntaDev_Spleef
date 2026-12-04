package com.ontadev.spleef.arena;

import com.ontadev.libs.ioc.Provider;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.message.Message;
import com.ontadev.libs.multiverse.model.BlockPosition;
import com.ontadev.libs.multiverse.model.CuboidRegion;
import com.ontadev.libs.multiverse.model.WorldInstance;
import com.ontadev.libs.multiverse.schematic.Schematic;
import com.ontadev.libs.multiverse.service.WorldService;
import com.ontadev.libs.service.ChatInputService;
import com.ontadev.libs.util.MainThreadExecutor;
import com.ontadev.spleef.game.MatchService;
import com.ontadev.spleef.game.Matchmaking;
import com.ontadev.spleef.menu.MenuService;
import com.ontadev.spleef.player.PlayerSessions;
import com.ontadev.spleef.player.PlayerState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

@Component
@RequiredArgsConstructor
public final class ArenaEditor {
    private final ArenaCatalog catalog;
    private final ArenaKits kits;
    private final MatchService matches;
    private final Provider<Matchmaking> matchmaking;
    private final MenuService menus;
    private final PlayerSessions sessions;
    private final MainThreadExecutor mainThread;
    private final JavaPlugin plugin;
    private final WorldService worlds;
    private final EditorTools editorTools;
    private final ArenaPublisher publisher;
    private final ChatInputService chatInput;
    private final Map<UUID, Editor> editors = new HashMap<>();
    private final Set<World> editorWorlds = new HashSet<>();

    public Editor session(UUID player) {
        return editors.get(player);
    }

    public boolean isEditing(UUID player) {
        return editors.containsKey(player);
    }

    public boolean owns(World world) {
        return editorWorlds.contains(world);
    }

    public void closeAll() {
        for (UUID id : new ArrayList<>(editors.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                closeEditor(player);
            }
        }
    }

    public void edit(Player player, String arenaId, String layoutId) {
        UUID id = player.getUniqueId();
        Arena arena = catalog.find(arenaId);
        ArenaLayout layout = arena == null ? null : arena.layouts.get(layoutId);
        if (!player.hasPermission("spleef.admin") || layout == null || matches.hasMatch(id)) {
            player.sendMessage("Редактор недоступен.");
            return;
        }

        Editor old = editors.get(id);
        if (old != null && old.arena == arena) {
            old.layout = layout;
            old.selected = layout.slots().get(0);
            if (old.world != null) {
                menus.open(player, "editor");
            }
            return;
        }
        if (old != null) {
            closeEditor(player);
            if (editors.containsKey(id)) {
                return;
            }
        }

        matchmaking.get().cancel(id);
        Editor editor = new Editor(arena, layout);
        editors.put(id, editor);

        CompletableFuture<Schematic> source = catalog.editorSchematic(arena);
        source.thenCompose(schematic -> worlds.create(plugin, catalog.settings(arena, schematic)))
                .whenCompleteAsync((instance, error) -> {
                    if (!plugin.isEnabled()) {
                        return;
                    }

                    if (editors.get(id) != editor || !player.isOnline()) {
                        if (instance != null) {
                            worlds.delete(instance);
                        }
                        return;
                    }
                    if (error != null) {
                        editors.remove(id);
                        player.sendMessage("Не удалось открыть мир редактора.");
                        plugin.getLogger().log(Level.WARNING, "Редактор " + arenaId, error);
                        return;
                    }

                    player.closeInventory();
                    try {
                        editor.state = sessions.backupInventory(player);
                    } catch (IllegalStateException failure) {
                        editors.remove(id, editor);
                        worlds.delete(instance);
                        player.sendMessage(failure.getMessage());
                        return;
                    }

                    editor.world = instance;
                    World world = instance.requireWorld();
                    editorWorlds.add(world);

                    ArenaSpawn point = editor.draft.get(editor.selected);
                    Location position = point == null
                            ? new Location(world, arena.floor.getMin().getX() + .5, arena.floor.getMin().getY() + 1,
                                    arena.floor.getMin().getZ() + .5)
                            : point.at(arena, world);

                    if (!player.teleport(position)) {
                        closeEditor(player);
                    } else {
                        PlayerState.clearInventory(player);
                        player.setGameMode(GameMode.CREATIVE);
                        player.setFlying(true);

                        editorTools.give(player);
                        menus.open(player, "editor");
                    }
                }, mainThread);
    }

    public void saveSpawn(Player player, String slot) {
        Editor editor = editors.get(player.getUniqueId());
        if (!player.hasPermission("spleef.admin") || editor == null || editor.world == null
                || player.getWorld() != editor.world.requireWorld() || !editor.layout.slots().contains(slot)) {
            player.sendMessage("Откройте редактор и укажите слот текущей раскладки.");
            return;
        }

        ArenaSpawn point = ArenaSpawn.from(editor.arena, player.getLocation());
        try {
            SpawnValidator.validateSpawn(editor.arena, slot, point, player.getWorld());
        } catch (IllegalArgumentException invalid) {
            player.sendMessage(invalid.getMessage());
            return;
        }

        editor.selected = slot;
        editor.draft.put(slot, point);
        editor.savedAt = System.currentTimeMillis();

        plugin.getLogger().info(player.getName() + " сохранил черновик " + editor.arena.id + "/" + slot
                + " для ревизии " + editor.arena.revision);
        player.sendMessage("Точка сохранена в черновик.");
    }

    public void toggleMapEdit(Player player) {
        Editor editor = editorHere(player);
        if (editor == null || editor.saving || catalog.loading(editor.arena.id)) {
            return;
        }

        editor.editBlocks = !editor.editBlocks;
        if (editor.editBlocks) {
            player.closeInventory();
            player.sendMessage("Меняйте блоки в творческом режиме. Жезл отмечает углы, компас открывает редактор.");
            player.sendMessage("Команды /spleef map pos1 и /spleef map pos2 отмечают блок под вами.");
        }
    }

    public void selectCorner(Player player, boolean first, Location location) {
        Editor editor = editorHere(player);
        if (editor == null || editor.saving || catalog.loading(editor.arena.id)) {
            return;
        }

        BlockPosition point = new BlockPosition(location.getBlockX(), location.getBlockY(), location.getBlockZ());
        if (first) {
            editor.first = point;
        } else {
            editor.second = point;
        }

        player.sendMessage("Угол " + (first ? "1" : "2") + ": " + point.getX() + ", " + point.getY() + ", " + point.getZ());
    }

    public void expandVert(Player player) {
        expandMap(player, "vert", 0);
    }

    public void expandMap(Player player, String axis, int blocks) {
        Editor editor = editorHere(player);
        if (editor == null) {
            player.sendMessage("Откройте редактор арены.");
            return;
        }
        if (editor.saving || catalog.loading(editor.arena.id)) {
            player.sendMessage("Дождитесь окончания подготовки арены.");
            return;
        }
        if (editor.first == null || editor.second == null) {
            player.sendMessage("Сначала отметьте два угла.");
            return;
        }
        if (!axis.equals("vert") && (blocks <= 0 || blocks > MapCapture.MAX_BLOCKS)) {
            player.sendMessage("Укажите положительное число блоков.");
            return;
        }

        int worldTop = player.getWorld().getMaxHeight() - 1;
        CuboidRegion region = new CuboidRegion(editor.first, editor.second);
        BlockPosition min = region.getMin(), max = region.getMax();
        int dx = axis.equals("x") ? blocks : 0;
        int dy = axis.equals("y") ? blocks : 0;
        int dz = axis.equals("z") ? blocks : 0;
        int lowY = axis.equals("vert") ? 0 : Math.max(0, min.getY() - dy);
        int highY = axis.equals("vert") ? worldTop : Math.min(worldTop, max.getY() + dy);

        long width = (long) region.getWidth() + 2L * dx;
        long length = (long) region.getLength() + 2L * dz;
        if (lowY > highY || width > MapCapture.MAX_BLOCKS || length > MapCapture.MAX_BLOCKS
                || width * length * (highY - lowY + 1) > MapCapture.MAX_BLOCKS) {
            player.sendMessage("Выделение выходит за допустимую высоту или превышает " + MapCapture.MAX_BLOCKS + " блоков.");
            return;
        }

        editor.first = new BlockPosition(min.getX() - dx, lowY, min.getZ() - dz);
        editor.second = new BlockPosition(max.getX() + dx, highY, max.getZ() + dz);

        player.sendMessage("Размер выделения: " + width + " × " + (highY - lowY + 1) + " × " + length
                + " блоков (X × Y × Z). Высота Y: " + lowY + "–" + highY + ".");
    }

    public void discardEditor(Player player) {
        Editor editor = editorHere(player);
        if (editor == null) {
            return;
        }
        if (editor.saving || catalog.loading(editor.arena.id)) {
            player.sendMessage("Дождитесь завершения сохранения или загрузки.");
            return;
        }

        closeEditor(player);
        if (editors.get(player.getUniqueId()) != editor) {
            menus.closeMenu(player);
            player.sendMessage("Редактор закрыт. Изменения черновика не сохранены.");
        }
    }

    public void changeKit(Player player, boolean resetKit, String side) {
        Editor editor = editorHere(player);
        if (editor == null) {
            player.sendMessage("Откройте редактор арены, чтобы настроить комплект матча.");
            return;
        }
        if (side != null && editor.arena.layouts.values().stream().noneMatch(layout -> layout.sides.containsKey(side))) {
            player.sendMessage("Сторона «" + side + "» не найдена в раскладках этой арены.");
            return;
        }

        if (resetKit) {
            kits.reset(editor.arena, side);
            player.sendMessage("Настройка комплекта сброшена.");
        } else if (kits.store(player, editor.arena, side)) {
            player.sendMessage("Комплект сохранён. Его получат игроки в новых матчах.");
        } else {
            player.sendMessage("Положите предметы для матча в инвентарь редактора.");
        }
    }

    public Editor editorHere(Player player) {
        if (!player.hasPermission("spleef.admin")) {
            return null;
        }

        Editor editor = editors.get(player.getUniqueId());
        return editor != null && editor.world != null && editor.world.requireWorld() == player.getWorld() ? editor : null;
    }

    public boolean mayEditBlocks(Player player, World world) {
        if (player.getWorld() != world) {
            return false;
        }

        Editor editor = editorHere(player);
        return editor != null && editor.editBlocks && !editor.saving && !catalog.loading(editor.arena.id);
    }

    public void rename(Player player) {
        Editor editor = editorHere(player);
        if (editor == null) {
            return;
        }
        if (catalog.find(editor.arena.id) != editor.arena) {
            player.sendMessage("Откройте актуальную редакцию арены.");
            return;
        }
        if (chatInput.isAwaiting(player)) {
            player.sendMessage("Сначала завершите текущий ввод в чате или напишите «отмена».");
            return;
        }

        player.closeInventory();
        editor.renaming = true;
        chatInput.requestText(player,
                new Message("<aqua>Введите новое название арены в чат.",
                        "<gray>До 48 символов. Напишите «отмена», чтобы вернуться."),
                input -> finishRename(player, editor, input),
                () -> finishRename(player, editor, null));
    }

    private void finishRename(Player player, Editor editor, String input) {
        editor.renaming = false;
        if (!plugin.isEnabled() || editorHere(player) != editor) {
            return;
        }

        if (input != null) {
            String name = input.strip();
            if (catalog.find(editor.arena.id) != editor.arena) {
                player.sendMessage("Откройте актуальную редакцию арены.");
            } else if (name.codePointCount(0, name.length()) > 48 || name.codePoints().anyMatch(Character::isISOControl)
                    || new Message(name).getFirstStringParsed().isBlank()) {
                player.sendMessage("Введите непустое название длиной до 48 символов.");
            } else {
                try {
                    publisher.rename(editor.arena, name);
                    player.sendMessage("Название арены сохранено.");
                } catch (IllegalStateException failure) {
                    player.sendMessage(failure.getMessage());
                    plugin.getLogger().log(Level.WARNING, "Не удалось переименовать арену " + editor.arena.id, failure);
                }
            }
        }

        menus.open(player, "editor");
    }

    public void saveMap(Player player) {
        publisher.saveMap(player);
    }

    public void publish(Player player) {
        publisher.publish(player);
    }

    public void closeEditor(Player player) {
        closeEditor(player, true);
    }

    public void closeEditor(Player player, boolean returnToLobby) {
        Editor editor = editors.remove(player.getUniqueId());
        if (editor != null && editor.renaming) {
            chatInput.cancel(player);
        }
        if (editor == null || editor.world == null) {
            return;
        }

        World world = editor.world.requireWorld();
        if (returnToLobby) {
            sessions.restore(player, editor.state, world);
        } else {
            sessions.restoreInventory(player, editor.state);
        }

        if (world.getPlayers().isEmpty()) {
            editorWorlds.remove(world);
            worlds.delete(editor.world);
        } else if (player.getWorld() == world) {
            editors.put(player.getUniqueId(), editor);
        }
    }

    public static final class Editor {
        @lombok.Getter
        final Arena arena;
        @lombok.Getter
        ArenaLayout layout;
        PlayerState state;
        final Map<String, ArenaSpawn> draft;
        @lombok.Getter
        String selected;
        @lombok.Getter
        long savedAt;
        @lombok.Getter
        WorldInstance world;
        @lombok.Getter
        BlockPosition first, second;
        @lombok.Getter
        boolean editBlocks, saving;
        boolean blocksChanged;
        private boolean renaming;

        public void selectSpawn(String slot) {
            if (layout.slots().contains(slot)) {
                selected = slot;
            }
        }

        public boolean hasSpawn(String slot) {
            return draft.containsKey(slot);
        }

        public ArenaSpawn selectedSpawn() {
            return draft.get(selected);
        }

        public void markBlocksChanged() {
            blocksChanged = true;
        }

        Editor(Arena arena, ArenaLayout layout) {
            this.arena = arena;
            this.layout = layout;

            draft = new LinkedHashMap<>(arena.spawns);
            selected = layout.slots().get(0);
        }
    }
}
