package com.ontadev.spleef.menu;

import com.ontadev.libs.menu.manager.MenuManager;
import com.ontadev.libs.message.Message;
import com.ontadev.spleef.arena.Arena;
import com.ontadev.spleef.arena.ArenaCatalog;
import com.ontadev.spleef.arena.ArenaEditor;
import com.ontadev.spleef.arena.ArenaLayout;
import com.ontadev.spleef.arena.ArenaSpawn;
import com.ontadev.spleef.game.CelebrationSettings;
import com.ontadev.spleef.game.Matchmaking;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public final class AdminMenu extends SpleefMenu {
    private final ArenaEditor arenaEditor;
    private final CelebrationSettings celebration;

    AdminMenu(MenuService menus, JavaPlugin plugin, MenuManager manager, String screen,
              ArenaCatalog catalog, Matchmaking matchmaking, ArenaEditor arenaEditor, CelebrationSettings celebration) {
        super(menus, plugin, manager, screen, catalog, matchmaking);

        this.arenaEditor = arenaEditor;
        this.celebration = celebration;
    }

    @Override
    boolean renderContents(Player player, Map<Integer, ItemStack> items) {
        switch (screen) {
            case "manage":
                return manage(player, items);
            case "celebration":
                return celebration(player, items);
            case "admin":
                return admin(player, items);
            case "kit":
                return kit(player, items);
            case "discard-map":
                return discardMap(player, items);
            case "editor":
                return editor(player, items);
            default:
                throw new IllegalStateException("Отсутствует экран " + screen);
        }
    }

    private boolean manage(Player player, Map<Integer, ItemStack> items) {
        if (!player.hasPermission("spleef.admin")) {
            return true;
        }

        List<Arena> managed = new ArrayList<>(catalog.all());
        for (int i = currentPage() * 45; i < Math.min(managed.size(), (currentPage() + 1) * 45); i++) {
            Arena arena = managed.get(i);
            boolean loading = catalog.loading(arena.id);
            String error = catalog.error(arena.id);
            Material material = loading ? (animationFrame() % 6 < 3 ? Material.CLOCK : Material.COMPASS)
                    : !arena.enabled || error != null ? Material.BARRIER : Material.MAP;
            String status = loading ? "Готовится новая копия."
                    : error == null ? "Нажмите, чтобы обновить карту из файла." : "Ошибка загрузки: " + error;

            int slot = i % 45;
            button(items, slot, material, catalog.displayName(arena.id), () -> catalog.hotload(player, arena.id),
                    arenaLore(arena, status, "ID: " + arena.id, "Ревизия: " + arena.revision,
                            arenaStatus(arena), readyCopies(arena)));
        }

        button(items, 47, Material.LAVA_BUCKET, "Создать арену", () -> catalog.createPreset(player),
                "Создать копию стандартной лавовой карты.", "Откроется редактор новой арены.");
        button(items, 48, Material.WRITABLE_BOOK, "Редактор карт", () -> menus.open(player, "admin"),
                "Выберите карту, чтобы изменить блоки, точки появления и комплект.");
        button(items, 50, Material.COMPASS, "Обновить все арены", () -> catalog.hotloadAll(player),
                "Загрузить настройки и карты из config.yml.");
        button(items, 51, Material.FIREWORK_ROCKET, "Празднование победы", () -> menus.open(player, "celebration"),
                "Настройте длительность салюта после победы.");

        pagination(items, managed.size());
        return true;
    }

    private boolean celebration(Player player, Map<Integer, ItemStack> items) {
        if (!player.hasPermission("spleef.admin")) {
            return true;
        }

        int seconds = celebration.seconds();
        Message lore = new Message(
                seconds == 0 ? "<gray>Салют выключен." : "<gray>Сейчас: " + seconds + " с.",
                "<gray>Настройка применяется к новым матчам.",
                "<gray>Если для режима задано своё время, используется оно."
        );
        putItem(items, 13, Material.FIREWORK_ROCKET, "Длительность празднования", lore);

        button(items, 20, Material.RED_DYE, "Уменьшить на 1 секунду",
                () -> celebration.change(player, -1, false), "Минимум 0 секунд. При нуле салюта не будет.");
        button(items, 24, Material.LIME_DYE, "Увеличить на 1 секунду",
                () -> celebration.change(player, 1, false), "Максимум 60 секунд.");
        button(items, 31, Material.CLOCK, "Вернуть 5 секунд",
                () -> celebration.change(player, 0, true), "Восстановить стандартную длительность празднования.");

        button(items, 45, Material.ARROW, "К управлению аренами", () -> menus.open(player, "manage"),
                "Изменения уже сохранены.");
        return false;
    }

    private boolean admin(Player player, Map<Integer, ItemStack> items) {
        if (!player.hasPermission("spleef.admin")) {
            return true;
        }

        int entryIndex = 0;
        for (Arena arena : catalog.all()) {
            for (ArenaLayout layout : arena.layouts.values()) {
                int index = entryIndex++;
                if (index < currentPage() * 45 || index >= (currentPage() + 1) * 45) {
                    continue;
                }

                int slot = index % 45;
                button(items, slot, Material.MAP, catalog.displayName(arena.id),
                        () -> arenaEditor.edit(player, arena.id, layout.id),
                        arenaLore(arena, "Нажмите, чтобы открыть редактор карты.",
                                "ID: " + arena.id, "Режим: " + modeName(layout.mode),
                                "Игроков: " + layout.players, "Набор точек: " + layout.id,
                                arenaStatus(arena), readyCopies(arena)));
            }
        }

        pagination(items, entryIndex);
        return true;
    }

    private boolean kit(Player player, Map<Integer, ItemStack> items) {
        button(items, 20, Material.CHEST, "Сохранить комплект для всех игроков",
                () -> arenaEditor.changeKit(player, false, null),
                "Соберите комплект в инвентаре редактора.", "Учитываются броня и вторая рука.",
                "Компас и жезл редактора в комплект не попадут.");

        button(items, 24, Material.DIAMOND_SHOVEL, "Вернуть стандартный комплект",
                () -> arenaEditor.changeKit(player, true, null),
                "Сбрасывает общий комплект этой арены.", "Комплекты отдельных сторон сохранятся.");

        button(items, 45, Material.ARROW, "Вернуться в редактор", () -> menus.open(player, "editor"),
                "Открыть карту и точки появления.");
        return false;
    }

    private boolean discardMap(Player player, Map<Integer, ItemStack> items) {
        button(items, 21, Material.LIME_DYE, "Продолжить редактирование", () -> menus.open(player, "editor"),
                "Вернуться к черновику карты.");

        button(items, 23, Material.BARRIER, "Выйти без сохранения", () -> arenaEditor.discardEditor(player),
                "Черновик блоков и спавнов будет удалён.", "Опубликованная карта останется доступна.");
        return false;
    }

    private boolean editor(Player player, Map<Integer, ItemStack> items) {
        UUID id = player.getUniqueId();
        ArenaEditor.Editor editor = arenaEditor.session(id);
        if (editor == null) {
            return true;
        }

        List<String> slots = editor.getLayout().slots();
        for (int i = currentPage() * 42; i < Math.min(slots.size(), (currentPage() + 1) * 42); i++) {
            String slot = slots.get(i);
            button(items, i % 42, slot.equals(editor.getSelected()) ? (animationFrame() % 8 < 6 ? Material.LIME_DYE : Material.LIME_STAINED_GLASS_PANE)
                            : Material.PAPER,
                    slot + (editor.hasSpawn(slot) ? " · задан" : ""), () -> editor.selectSpawn(slot),
                    "Выбрать точку появления для просмотра или записи.");
        }

        ArenaSpawn preview = editor.selectedSpawn();
        button(items, 48, Material.COMPASS, preview == null ? "Осмотреть арену" : "Показать спавн " + editor.getSelected(), () -> {
            ArenaSpawn selected = editor.selectedSpawn();
            player.closeInventory();
            if (selected != null && editor.getWorld() != null) {
                player.teleport(selected.at(editor.getArena(), editor.getWorld().requireWorld()));
            }
        }, "Закрыть меню и перейти к выбранной точке, если она задана.");

        boolean saved = System.currentTimeMillis() - editor.getSavedAt() < 1000;
        button(items, 49, saved ? Material.LIME_DYE : Material.WRITABLE_BOOK,
                saved ? "Спавн сохранён в черновик" : "Записать спавн " + editor.getSelected(),
                () -> arenaEditor.saveSpawn(player, editor.getSelected()),
                "Записать текущее положение игрока и направление взгляда в черновик.");
        button(items, 50, Material.EMERALD, "Опубликовать спавны", () -> arenaEditor.publish(player),
                "Сохранить только точки появления игроков.");

        button(items, 47, Material.BRICKS, editor.isEditBlocks() ? "Остановить редактирование блоков" : "Редактировать карту",
                () -> arenaEditor.toggleMapEdit(player),
                "Открыть доступ к установке и разрушению блоков.", "Инструменты редактора находятся в панели быстрого доступа.");
        button(items, 51, Material.BLAZE_ROD, cornerLabel(1, editor.getFirst()),
                () -> arenaEditor.selectCorner(player, true, player.getLocation().add(0, -1, 0)),
                "Отметить первый угол выделения на блоке под ногами.");
        button(items, 52, Material.BLAZE_ROD, cornerLabel(2, editor.getSecond()),
                () -> arenaEditor.selectCorner(player, false, player.getLocation().add(0, -1, 0)),
                "Отметить второй угол выделения на блоке под ногами.");
        button(items, 45, Material.CHEST, editor.isSaving() || catalog.loading(editor.getArena().id)
                ? "Сохранение карты…" : "Сохранить карту", () -> arenaEditor.saveMap(player),
                "Сохранить выделенные блоки и спавны.", "Обновлённую карту получат новые матчи.");
        button(items, 43, Material.CHEST, "Комплект для матча", () -> menus.open(player, "kit"),
                "Настройте предметы, которые получат игроки на этой арене.");

        button(items, 42, Material.NAME_TAG, "Переименовать арену", () -> arenaEditor.rename(player),
                "Сейчас: " + catalog.displayName(editor.getArena().id), " ",
                "Введите новое название в чат. ID арены не изменится.");

        button(items, 44, Material.BARRIER, "Выйти без сохранения", () -> menus.open(player, "discard-map"),
                "Вернуться туда, откуда вы открыли редактор.", "Потребуется подтверждение.");

        pagination(items, slots.size(), 42);
        return true;
    }

}
