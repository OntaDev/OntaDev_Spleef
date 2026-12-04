package com.ontadev.spleef.menu;

import com.ontadev.libs.ioc.Provider;
import com.ontadev.libs.ioc.annotation.lifecycle.PostConstruct;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.menu.manager.MenuManager;
import com.ontadev.libs.message.Message;
import com.ontadev.spleef.arena.ArenaCatalog;
import com.ontadev.spleef.arena.ArenaEditor;
import com.ontadev.spleef.game.CelebrationSettings;
import com.ontadev.spleef.game.MatchService;
import com.ontadev.spleef.game.Matchmaking;
import com.ontadev.spleef.progress.ProgressService;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.java.JavaPlugin;

@Component
@RequiredArgsConstructor
public final class MenuService {
    private final ArenaCatalog catalog;
    private final Provider<ArenaEditor> editor;
    private final Matchmaking matchmaking;
    private final MatchService matches;
    private final ProgressService ratings;
    private final CelebrationSettings celebration;
    private final JavaPlugin plugin;
    private final MenuManager manager;

    private final Map<UUID, Boolean> sounds = new HashMap<>();
    private final Map<UUID, Inventory> openMenus = new HashMap<>();

    @Getter
    @Accessors(fluent = true)
    private MenuSettings settings;

    @PostConstruct
    private void start() {
        if (!new File(plugin.getDataFolder(), "menu.yml").exists()) {
            plugin.saveResource("menu.yml", false);
        }

        settings = new MenuSettings(defaultMenu());
        reloadMenus(null);
    }

    public void stop() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            closeMenu(player);
        }
    }

    void track(UUID player, Inventory view) {
        openMenus.put(player, view);
    }

    void untrack(UUID player, Inventory view) {
        openMenus.remove(player, view);
    }

    void notifyBackgroundSearch(Player player) {
        UUID playerId = player.getUniqueId();
        Matchmaking.Entry search = matchmaking.activeSearch(playerId);
        if (search == null || !plugin.isEnabled()) {
            return;
        }

        // При закрытии старого окна Bukkit ещё может открывать новое.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || matches.hasMatch(playerId)
                    || matchmaking.activeSearch(playerId) != search || openMenus.containsKey(playerId)) {
                return;
            }

            InventoryType top = player.getOpenInventory().getTopInventory().getType();
            if (top != InventoryType.CRAFTING && top != InventoryType.CREATIVE) {
                return;
            }

            player.sendMessage(new Message("<aqua>Поиск матча продолжается в фоне.").getFirstComponentParsed());

            var cancelButton = new Message("<red>[Отменить поиск]").getFirstComponentParsed()
                    .clickEvent(ClickEvent.runCommand("/spleef cancel-search " + search.getSearchId()));
            var openButton = new Message("<green>[Открыть меню]").getFirstComponentParsed()
                    .clickEvent(ClickEvent.runCommand("/spleef"));

            player.sendMessage(cancelButton.append(net.kyori.adventure.text.Component.space()).append(openButton));
        });
    }

    private YamlConfiguration defaultMenu() {
        try (Reader reader = new InputStreamReader(
                Objects.requireNonNull(plugin.getResource("menu.yml")), StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public void reloadMenus(Player player) {
        try {
            YamlConfiguration config =
                    new YamlConfiguration();
            config.load(new File(plugin.getDataFolder(), "menu.yml"));
            config.setDefaults(defaultMenu());
            settings = new MenuSettings(config);

            if (player != null) {
                player.sendMessage("Меню обновлено. Новые настройки видны при следующем открытии.");
            }
        } catch (Exception failure) {
            plugin.getLogger().log(Level.WARNING, "Не удалось загрузить menu.yml", failure);
            if (player != null) {
                player.sendMessage("Ошибка в menu.yml: " + failure.getMessage());
            }
        }
    }

    public boolean sound(Player player) {
        return sounds.getOrDefault(player.getUniqueId(),
                plugin.getConfig().getBoolean("profiles." + player.getUniqueId() + ".sound", true));
    }

    public void toggleSound(Player player) {
        boolean next = !sound(player);
        sounds.put(player.getUniqueId(), next);

        plugin.reloadConfig();
        plugin.getConfig().set("profiles." + player.getUniqueId() + ".sound", next);
        plugin.saveConfig();
    }

    public void open(Player player, String screen) {
        if (player == null || !player.isOnline() || !plugin.isEnabled()) {
            return;
        }
        if (matches.hasMatch(player.getUniqueId())) {
            return;
        }

        switch (screen) {
            case "manage":
            case "celebration":
            case "admin":
            case "kit":
            case "discard-map":
            case "editor":
                new AdminMenu(this, plugin, manager, screen, catalog, matchmaking, editor.get(), celebration).open(player);
                break;
            default:
                new PlayerMenu(this, plugin, manager, screen, catalog, matchmaking, ratings).open(player);
        }
    }

    public void closeMenu(Player player) {
        if (player.getOpenInventory().getTopInventory() == openMenus.get(player.getUniqueId())) {
            player.closeInventory();
        }
    }

}
