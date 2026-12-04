package com.ontadev.spleef.menu;

import com.ontadev.libs.menu.manager.MenuManager;
import com.ontadev.libs.message.Message;
import com.ontadev.spleef.arena.Arena;
import com.ontadev.spleef.arena.ArenaCatalog;
import com.ontadev.spleef.game.Matchmaking;
import com.ontadev.libs.player.PlayerSnapshot;
import com.ontadev.spleef.progress.ProgressService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public final class PlayerMenu extends SpleefMenu {
    private final ProgressService ratings;

    PlayerMenu(MenuService menus, JavaPlugin plugin, MenuManager manager, String screen,
               ArenaCatalog catalog, Matchmaking matchmaking, ProgressService ratings) {
        super(menus, plugin, manager, screen, catalog, matchmaking);

        this.ratings = ratings;
    }

    @Override
    public void onClose(PlayerSnapshot snapshot, Player player, Inventory inventory) {
        super.onClose(snapshot, player, inventory);

        if ("search".equals(screen)) {
            menus.notifyBackgroundSearch(player);
        }
    }

    @Override
    boolean renderContents(Player player, Map<Integer, ItemStack> items) {
        switch (screen) {
            case "main":
                return main(player, items);
            case "modes":
                return modes(player, items);
            case "arenas":
                return arenas(player, items);
            case "search":
                return search(player, items);
            case "top":
                return top(player, items);
            case "profile":
                return profile(player, items);
            default:
                throw new IllegalStateException("Отсутствует экран " + screen);
        }
    }

    private boolean main(Player player, Map<Integer, ItemStack> items) {
        UUID id = player.getUniqueId();
        mainButton(items, "quick", player, () -> matchmaking.join(player, matchmaking.mode(player), null));
        mainButton(items, "ranked", player, () -> matchmaking.join(player, "ranked", null));
        mainButton(items, "mode", player, () -> menus.open(player, "modes"));
        mainButton(items, "arenas", player, () -> menus.open(player, "arenas"));
        mainButton(items, "top", player, () -> menus.open(player, "top"));
        mainButton(items, "profile", player, () -> menus.open(player, "profile"));

        if (matchmaking.isSearching(id)) {
            mainButton(items, "search", player, () -> menus.open(player, "search"));
        }
        if (player.hasPermission("spleef.admin")) {
            mainButton(items, "admin", player, () -> menus.open(player, "manage"));
        }
        return false;
    }

    private boolean modes(Player player, Map<Integer, ItemStack> items) {
        for (int i = 0; i < Matchmaking.MODES.size(); i++) {
            String mode = Matchmaking.MODES.get(i);
            boolean selected = mode.equals(matchmaking.mode(player));
            Material icon = selected && animationFrame() % 8 >= 6 ? Material.LIME_DYE : MODE_ICONS[i];

            button(items, 11 + i, icon, (selected ? "✓ " : "") + MODE_NAMES[i], () -> {
                matchmaking.selectMode(player.getUniqueId(), mode);
                menus.open(player, "main");
            }, MODE_LORE[i], selected ? "Этот режим выбран." : "Нажмите, чтобы выбрать режим.");
        }

        return true;
    }

    private boolean arenas(Player player, Map<Integer, ItemStack> items) {
        UUID id = player.getUniqueId();
        button(items, 49, Material.COMPASS, "Случайная арена",
                () -> matchmaking.join(player, matchmaking.mode(player), null),
                "Подберём подходящую карту для выбранного режима.");

        List<Arena> arenas = new ArrayList<>();
        for (Arena arena : catalog.all()) {
            if (arena.enabled && arena.layouts.values().stream()
                    .anyMatch(layout -> Matchmaking.fits(layout, matchmaking.mode(player)))) {
                arenas.add(arena);
            }
        }

        for (int i = currentPage() * 45; i < Math.min(arenas.size(), (currentPage() + 1) * 45); i++) {
            Arena arena = arenas.get(i);
            String sizes = arena.layouts.values().stream()
                    .filter(layout -> Matchmaking.fits(layout, matchmaking.mode(player)))
                    .map(layout -> Integer.toString(layout.players)).distinct()
                    .collect(Collectors.joining(", "));
            boolean selected = arena.id.equals(matchmaking.preferredArena(id));
            Material icon = selected && animationFrame() % 8 >= 6 ? Material.GLOWSTONE_DUST
                    : Material.MAP;

            int slot = i % 45;
            button(items, slot, icon, catalog.displayName(arena.id),
                    () -> matchmaking.join(player, matchmaking.mode(player), arena.id),
                    arenaLore(arena, "Нажмите, чтобы встать в очередь.",
                            "Режим: " + modeName(matchmaking.mode(player)), "Игроков: " + sizes));
        }

        pagination(items, arenas.size());
        return true;
    }

    private boolean search(Player player, Map<Integer, ItemStack> items) {
        UUID id = player.getUniqueId();
        EntryView search = new EntryView(matchmaking, id);
        if (search.entry != null) {
            String mode = modeName(search.entry.mode);
            String arenaName = search.entry.arena == null ? "Случайная" : catalog.displayName(search.entry.arena);

            int count = 0;
            for (Matchmaking.Entry entry : matchmaking.waiting()) {
                if (entry.mode.equals(search.entry.mode)
                        && (search.entry.arena == null || entry.arena == null || search.entry.arena.equals(entry.arena))) {
                    count++;
                }
            }

            long seconds = (System.currentTimeMillis() - search.entry.since) / 1000;
            Message lore = new Message(
                    "<gray>Режим: <white>" + mode,
                    "<gray>Арена: <white>" + arenaName,
                    " ",
                    "<gray>Время поиска: <white>" + seconds + " с"
            );
            if (search.reserved) {
                lore.add("<gray>Статус: <aqua>Подготовка мира");
            } else {
                lore.add("<gray>Игроков в очереди: <white>" + count);
            }

            putItem(items, 13, Material.CLOCK, "Поиск матча", lore);

            int head = animationFrame() % 9;
            for (int i = 0; i < 9; i++) {
                int distance = (head + 9 - i) % 9;
                items.put(27 + i, pane(distance == 0 ? Material.LIME_STAINED_GLASS_PANE
                        : distance < 3 ? Material.GREEN_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE));
            }

            if (!search.reserved && search.entry.arena != null) {
                button(items, 48, Material.COMPASS, "Искать случайную арену",
                        () -> matchmaking.join(player, search.entry.mode, null),
                        "Продолжить поиск среди всех подходящих карт.");
            }

            button(items, 49, Material.BARRIER, "Отменить поиск", () -> {
                if (matchmaking.cancelSearch(id, search.entry.getSearchId().toString())) {
                    menus.open(player, "main");
                }
            }, "Выйти из очереди и вернуться в главное меню.");
        }
        return true;
    }

    private boolean top(Player player, Map<Integer, ItemStack> items) {
        List<Map.Entry<UUID, Integer>> standings = new ArrayList<>(ratings.standings().entrySet());
        standings.sort(Map.Entry.<UUID, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));

        for (int i = currentPage() * 45; i < Math.min(standings.size(), (currentPage() + 1) * 45); i++) {
            Map.Entry<UUID, Integer> row = standings.get(i);
            String name = Bukkit.getOfflinePlayer(row.getKey()).getName();
            String playerName = name == null ? row.getKey().toString() : name;

            putItem(items, i % 45, Material.GOLD_NUGGET, "#" + (i + 1) + " " + playerName,
                    new Message("<gray>Рейтинг: <white>" + row.getValue()));
        }

        if (standings.isEmpty()) {
            putItem(items, 13, Material.PAPER, "Рейтинговых результатов пока нет", null);
        }

        pagination(items, standings.size());
        return true;
    }

    private boolean profile(Player player, Map<Integer, ItemStack> items) {
        UUID id = player.getUniqueId();
        putItem(items, 13, Material.EXPERIENCE_BOTTLE, "Рейтинг дуэлей",
                new Message("<gray>" + ratings.get(id)));

        ProgressService.Stats stats = ratings.stats(id);
        putItem(items, 29, Material.GOLD_INGOT, "Выигранные матчи", new Message("<gray>" + stats.wins));
        putItem(items, 31, Material.IRON_INGOT, "Проигранные матчи", new Message("<gray>" + stats.losses));
        putItem(items, 33, Material.SNOW_BLOCK, "Сломано снежных блоков", new Message("<gray>" + stats.snow));

        button(items, 22, Material.NOTE_BLOCK, menus.sound(player) ? "Звуки включены" : "Звуки выключены",
                () -> menus.toggleSound(player), "Включить или выключить звук кнопок меню.");
        return true;
    }

    private static final class EntryView {
        final Matchmaking.Entry entry;
        final boolean reserved;

        EntryView(Matchmaking matchmaking, UUID id) {
            Matchmaking.Entry active = matchmaking.reservation(id);
            reserved = active != null;
            entry = reserved ? active : matchmaking.waiting(id);
        }
    }
}
