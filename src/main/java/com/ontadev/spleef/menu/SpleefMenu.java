package com.ontadev.spleef.menu;

import com.ontadev.libs.item.ItemModel;
import com.ontadev.libs.menu.AbstractMenu;
import com.ontadev.libs.menu.MenuSession;
import com.ontadev.libs.menu.manager.MenuManager;
import com.ontadev.libs.menu.task.MenuTask;
import com.ontadev.libs.message.Message;
import com.ontadev.libs.message.Placeholders;
import com.ontadev.libs.multiverse.model.BlockPosition;
import com.ontadev.libs.player.PlayerSnapshot;
import com.ontadev.spleef.arena.Arena;
import com.ontadev.spleef.arena.ArenaCatalog;
import com.ontadev.spleef.game.Matchmaking;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

abstract class SpleefMenu extends AbstractMenu {
    private static final int MENU_COLUMNS = 9;
    private static final int MENU_ROWS = 6;
    private static final int SNOW_TRAVEL_STEPS = MENU_ROWS + 3;
    private static final int LAST_OPENING_STEP = MENU_COLUMNS / 2 + (MENU_ROWS - 1) / 2 + 1;
    private static final int OPENING_STEP_TICKS = 2;
    private static final int FIRE_CRACKLE_STEP = 2;
    private static final Material BACKGROUND_PANE = Material.BLUE_STAINED_GLASS_PANE;
    private static final Material SNOW_PANE = Material.WHITE_STAINED_GLASS_PANE;
    private static final Material SNOW_TRAIL_PANE = Material.LIGHT_BLUE_STAINED_GLASS_PANE;

    static final Material[] MODE_ICONS = {Material.IRON_SHOVEL, Material.SNOWBALL,
            Material.SHIELD, Material.TOTEM_OF_UNDYING, Material.DIAMOND_SHOVEL};
    static final String[] MODE_NAMES = {"Дуэль", "Каждый за себя", "Команды", "Один против всех", "Рейтинговая дуэль"};
    static final String[] MODE_LORE = {"Два игрока, побеждает последний оставшийся.",
            "Каждый играет за себя. Побеждает последний оставшийся.", "Соперники играют командами.",
            "Один игрок против группы.", "Дуэль с изменением рейтинга по итогам матча."};
    final MenuService menus;
    final ArenaCatalog catalog;
    final Matchmaking matchmaking;
    final String screen;

    private final JavaPlugin plugin;
    private final MenuSettings settings;
    private final Map<Integer, Runnable> clickActions = new HashMap<>();
    private final Map<Material, ItemStack> panes = new EnumMap<>(Material.class);
    private final boolean openingEnabled;
    private int openingStep;
    private int frame;
    private int page;

    SpleefMenu(MenuService menus, JavaPlugin plugin, MenuManager manager, String screen,
               ArenaCatalog catalog, Matchmaking matchmaking) {
        this.menus = menus;
        this.catalog = catalog;
        this.matchmaking = matchmaking;
        this.plugin = plugin;
        this.screen = screen;

        settings = menus.settings();
        openingEnabled = !screen.equals("main") || settings.opening;

        setMenuManager(manager);
    }

    @Override
    public Message title(PlayerSnapshot snapshot) {
        return new Message(settings.title(screen));
    }

    @Override
    public int size() {
        return MENU_COLUMNS * MENU_ROWS;
    }

    @Override
    public void onOpen(PlayerSnapshot snapshot, Player player, Inventory inventory) {
        openingStep = openingEnabled ? 0 : LAST_OPENING_STEP;
        frame = 0;

        menus.track(player.getUniqueId(), inventory);
        render(player, inventory);

        if (openingEnabled && menus.sound(player)) {
            player.playSound(player.getLocation(), Sound.ITEM_FLINTANDSTEEL_USE, .45f, 1.1f);
        }
    }

    @Override
    public void onClose(PlayerSnapshot snapshot, Player player, Inventory inventory) {
        menus.untrack(player.getUniqueId(), inventory);
    }

    @Override
    public Collection<MenuTask> tasks() {
        int period = screen.equals("main") ? settings.period : 5;
        MenuTask snowfall = MenuTask.every(period, this::animate);
        if (!openingEnabled) {
            return List.of(snowfall);
        }

        List<MenuTask> tasks = new ArrayList<>();
        for (int step = 1; step <= LAST_OPENING_STEP; step++) {
            int scheduledStep = step;
            tasks.add(MenuTask.once(step * OPENING_STEP_TICKS, session -> renderOpeningStep(session, scheduledStep)));
        }
        tasks.add(snowfall);
        return tasks;
    }

    private void renderOpeningStep(MenuSession session, int step) {
        if (!isCurrent(session)) {
            return;
        }

        Player player = session.getPlayer();
        openingStep = step;
        render(player, session.getInventory());

        if (step == FIRE_CRACKLE_STEP && menus.sound(player)) {
            player.playSound(player.getLocation(), Sound.BLOCK_FIRE_AMBIENT, .35f, 1.15f);
        }
    }

    private boolean isCurrent(MenuSession session) {
        Player player = session.getPlayer();
        Inventory view = session.getInventory();
        if (player.getOpenInventory().getTopInventory() == view) {
            return true;
        }

        session.setClosed(true);
        menus.untrack(player.getUniqueId(), view);
        return false;
    }

    private void animate(MenuSession session) {
        if (!isCurrent(session)) {
            return;
        }

        Player player = session.getPlayer();
        UUID playerId = player.getUniqueId();
        Inventory view = session.getInventory();

        if (screen.equals("search") && !matchmaking.isSearching(playerId)) {
            player.closeInventory();
            return;
        }

        if (isOpening()) {
            return;
        }

        frame++;

        render(player, view);
    }

    final int animationFrame() {
        return frame;
    }

    final int currentPage() {
        return page;
    }

    abstract boolean renderContents(Player player, Map<Integer, ItemStack> items);

    private void render(Player player, Inventory view) {
        clickActions.clear();
        Map<Integer, ItemStack> items = new HashMap<>();

        paintMenuContents(player, items);
        if (isOpening()) {
            paintBurningCover(items);
        }

        for (int slot = 0; slot < view.getSize(); slot++) {
            ItemStack desired = items.get(slot);
            if (!Objects.equals(view.getItem(slot), desired)) {
                view.setItem(slot, desired);
            }
        }
    }

    private boolean isOpening() {
        return openingStep < LAST_OPENING_STEP;
    }

    private void paintMenuContents(Player player, Map<Integer, ItemStack> items) {
        boolean showBackButton = renderContents(player, items);
        if (showBackButton && !screen.equals("editor")) {
            button(items, 45, Material.ARROW, "Главное меню", () -> menus.open(player, "main"),
                    "Вернуться к выбору игры и профилю.");
        }

        paintSnowBackground(items);
    }

    private void paintBurningCover(Map<Integer, ItemStack> items) {
        for (int slot = 0; slot < size(); slot++) {
            int depth = distanceFromCenter(slot) - openingStep;
            if (depth < 0) {
                continue;
            }

            items.put(slot, pane(burningPane(depth, slot + openingStep)));
            clickActions.remove(slot);
        }
    }

    private static int distanceFromCenter(int slot) {
        int row = slot / MENU_COLUMNS;
        int column = slot % MENU_COLUMNS;
        int rowDistance = Math.min(Math.abs(row - (MENU_ROWS - 1) / 2), Math.abs(row - MENU_ROWS / 2));
        return rowDistance + Math.abs(column - MENU_COLUMNS / 2);
    }

    private static Material burningPane(int depth, int flicker) {
        if (depth == 0) {
            return flicker % 2 == 0 ? Material.YELLOW_STAINED_GLASS_PANE : Material.ORANGE_STAINED_GLASS_PANE;
        }
        if (depth == 1) {
            return Material.RED_STAINED_GLASS_PANE;
        }

        return Material.WHITE_STAINED_GLASS_PANE;
    }

    private void paintSnowBackground(Map<Integer, ItemStack> items) {
        int flakeCount = Math.max(1, Math.min(settings.snowCount, MENU_COLUMNS - 1));
        long openingFrames = openingEnabled ? openingStep : 0;
        long currentFrame = Integer.toUnsignedLong(frame) + openingFrames;

        // Снежинки рисуем раньше следов, чтобы следы их не перекрывали.
        for (int flake = 0; flake < flakeCount; flake++) {
            paintFlake(items, flake, currentFrame, 0, SNOW_PANE);
        }

        for (int flake = 0; flake < flakeCount; flake++) {
            paintFlake(items, flake, currentFrame, 1, SNOW_TRAIL_PANE);
        }

        for (int slot = 0; slot < size(); slot++) {
            items.putIfAbsent(slot, pane(BACKGROUND_PANE));
        }
    }

    private void paintFlake(Map<Integer, ItemStack> items, int flake, long currentFrame,
                            int trailLength, Material material) {
        int speed = 1 + flake % 3;
        long progress = currentFrame / speed + flake * 2L;
        int row = (int) (progress % SNOW_TRAVEL_STEPS) - 1 - trailLength;
        if (row < 0 || row >= MENU_ROWS) {
            return;
        }

        long fall = progress / SNOW_TRAVEL_STEPS;
        int startColumn = (int) ((flake * 5L + fall * 2L) % MENU_COLUMNS);
        int drift = flake % 2 == 0 ? 1 : -1;
        int column = Math.abs(startColumn + drift * (row / 3));

        // У края снежинка меняет направление, а не прыгает через меню.
        int lastColumn = MENU_COLUMNS - 1;
        if (column > lastColumn) {
            column = 2 * lastColumn - column;
        }

        int slot = row * MENU_COLUMNS + column;
        items.putIfAbsent(slot, pane(material));
    }

    final void mainButton(Map<Integer, ItemStack> items, String id, Player player, Runnable action) {
        MenuSettings.Button button = settings.button(id);
        Material icon = button.pulse != null && frame % 8 >= 6 ? button.pulse : button.icon;
        Placeholders placeholders = Placeholders.of("mode", modeName(matchmaking.mode(player)));

        Message name = new Message(expandButtonText(button.name, placeholders));
        Message lore = new Message();
        for (String line : button.lore) {
            lore.add(expandButtonText(line, placeholders));
        }

        items.put(button.slot, createItem(icon, name, lore));
        clickActions.put(button.slot, action);
    }

    private static String expandButtonText(String text, Placeholders placeholders) {
        return placeholders.apply(text.replace("{mode}", "<mode>")).stream().findFirst().orElse("");
    }

    final ItemStack pane(Material material) {
        return panes.computeIfAbsent(material, key -> createItem(key, new Message(" "), null));
    }

    static String modeName(String mode) {
        int index = Matchmaking.MODES.indexOf(mode);
        return index < 0 ? mode : MODE_NAMES[index];
    }

    final String cornerLabel(int index, BlockPosition point) {
        return point == null ? "Отметить угол " + index + " под собой"
                : "Угол " + index + " · " + point.getX() + ", " + point.getY() + ", " + point.getZ();
    }

    final String arenaStatus(Arena arena) {
        return "Статус: " + (arena.enabled ? "Включена" : "Выключена");
    }

    final String readyCopies(Arena arena) {
        return "Готовых копий: " + catalog.readyCopies(arena);
    }

    static Message arenaLore(Arena arena, String hint, String... details) {
        List<String> lines = new ArrayList<>(arena.description);
        if (lines.stream().allMatch(String::isBlank)) {
            lines.clear();
            if (arena.schematic == null) {
                lines.add("Стандартная арена");
            }
        }

        if (!lines.isEmpty() && !lines.get(lines.size() - 1).isBlank()) {
            lines.add(" ");
        }
        lines.addAll(List.of(details));
        lines.add(" ");
        lines.add(hint);

        return grayLore(lines);
    }

    final void pagination(Map<Integer, ItemStack> items, int size) {
        pagination(items, size, 45);
    }

    final void pagination(Map<Integer, ItemStack> items, int size, int pageSize) {
        if (page > 0) {
            button(items, 46, Material.ARROW, "Предыдущая страница", () -> page--,
                    "Перейти на страницу " + page + ".");
        }

        if ((page + 1) * pageSize < size) {
            button(items, 53, Material.ARROW, "Следующая страница", () -> page++,
                    "Перейти на страницу " + (page + 2) + ".");
        }
    }

    final void button(Map<Integer, ItemStack> items, int slot, Material material, String name,
                      Runnable action, String... lines) {
        button(items, slot, material, name, action, grayLore(List.of(lines)));
    }

    final void button(Map<Integer, ItemStack> items, int slot, Material material, String name,
                      Runnable action, Message lore) {
        putItem(items, slot, material, name, lore);
        clickActions.put(slot, action);
    }

    final void putItem(Map<Integer, ItemStack> items, int slot, Material material, String name, Message lore) {
        Message displayName = new Message(itemNameColor(material) + name);
        items.put(slot, createItem(material, displayName, lore));
    }

    private static Message grayLore(List<String> lines) {
        Message lore = new Message();
        for (String line : lines) {
            lore.add("<gray>" + line);
        }

        return lore;
    }

    private static ItemStack createItem(Material material, Message name, Message lore) {
        return ItemModel.builder()
                .material(material)
                .name(name)
                .lore(lore)
                .build()
                .toItemStack();
    }

    private static String itemNameColor(Material material) {
        switch (material) {
            case BARRIER:
                return "<red>";
            case EMERALD:
            case EMERALD_BLOCK:
            case LIME_DYE:
                return "<green>";
            case GOLD_INGOT:
            case GOLD_NUGGET:
                return "<gold>";
            default:
                return "<aqua>";
        }
    }

    @Override
    public boolean onClick(PlayerSnapshot snapshot, InventoryClickEvent event) {
        event.setCancelled(true);
        Runnable action = clickActions.get(event.getRawSlot());

        if (action != null && event.getWhoClicked() instanceof Player) {
            Player player = (Player) event.getWhoClicked();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.getOpenInventory().getTopInventory() != event.getView().getTopInventory()) {
                    return;
                }

                if (menus.sound(player)) {
                    player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, .5f, 1);
                }

                action.run();
            });
        }

        return true;
    }

}
