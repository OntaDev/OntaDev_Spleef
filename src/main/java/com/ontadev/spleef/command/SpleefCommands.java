package com.ontadev.spleef.command;

import com.ontadev.libs.ioc.annotation.lifecycle.PostConstruct;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.spleef.arena.Arena;
import com.ontadev.spleef.arena.ArenaCatalog;
import com.ontadev.spleef.arena.ArenaEditor;
import com.ontadev.spleef.game.MatchMessages;
import com.ontadev.spleef.game.Matchmaking;
import com.ontadev.spleef.menu.MenuService;
import com.ontadev.spleef.player.PlayerSessions;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

@Component
@RequiredArgsConstructor
public class SpleefCommands implements TabExecutor {
    private final ArenaCatalog catalog;
    private final ArenaEditor editor;
    private final Matchmaking matchmaking;
    private final MenuService menus;
    private final PlayerSessions sessions;
    private final MatchMessages messages;
    private final JavaPlugin plugin;

    @PostConstruct
    private void register() {
        PluginCommand command = Objects.requireNonNull(plugin.getCommand("spleef"));
        command.setExecutor(this);
        command.setTabCompleter(this);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            return false;
        }

        Player player = (Player) sender;
        if (args.length == 0) {
            UUID playerId = player.getUniqueId();
            if (editor.isEditing(playerId)) {
                menus.open(player, "editor");
            } else {
                menus.open(player, matchmaking.isSearching(playerId) ? "search" : "main");
            }
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "join":
                if (args.length < 2 || args.length > 3) {
                    return false;
                }
                matchmaking.join(player, args[1], args.length == 3 ? args[2] : null);
                return true;

            case "cancel-search":
                if (args.length != 2) {
                    return false;
                }
                if (matchmaking.cancelSearch(player.getUniqueId(), args[1])) {
                    player.sendMessage("Поиск матча отменён.");
                } else {
                    player.sendMessage("Этот поиск уже завершён или был заменён новым.");
                }
                return true;

            case "leave":
                sessions.leave(player);
                menus.closeMenu(player);
                return true;

            case "party":
                return matchmaking.party(player, args);
            case "map":
                return mapCommand(player, args);

            case "top":
                if (args.length > 2) {
                    return false;
                }
                if (args.length == 2 && !args[1].equals("ranked") && !args[1].equals("duel")) {
                    player.sendMessage("Рейтинг доступен для дуэлей.");
                    return true;
                }
                menus.open(player, "top");
                return true;

            case "admin":
                if (!player.hasPermission("spleef.admin")) {
                    player.sendMessage("Требуется spleef.admin.");
                    return true;
                }

                if (args.length == 1) {
                    menus.open(player, "manage");
                    return true;
                }

                if (args.length == 3 && args[1].equals("menu") && args[2].equals("reload")) {
                    menus.reloadMenus(player);
                    return true;
                }
                if (args.length == 3 && args[1].equals("messages") && args[2].equals("reload")) {
                    player.sendMessage(messages.reload() ? "Сообщения Spleef обновлены."
                            : "Не удалось загрузить messages.yml. Подробности в логе сервера.");
                    return true;
                }

                if (args[1].equals("create") && (args.length == 3 || args.length == 5)) {
                    try {
                        if (args.length == 3) {
                            catalog.createStandardArena(player, args[2]);
                        } else {
                            catalog.createArena(player, args[2], Integer.parseInt(args[3]), Integer.parseInt(args[4]));
                        }
                    } catch (NumberFormatException failure) {
                        player.sendMessage("Используйте /spleef admin create <имя> [ширина длина].");
                    }
                    return true;
                }

                if (args.length == 2 && args[1].equals("reload")) {
                    catalog.hotloadAll(player);
                    return true;
                }
                if (args.length == 3 && args[1].equals("reload")) {
                    catalog.hotload(player, args[2]);
                    return true;
                }

                if (args.length == 4 && args[1].equals("edit")) {
                    editor.edit(player, args[2], args[3]);
                    return true;
                }

                if (args.length == 4 && args[1].equals("spawn") && args[2].equals("set")) {
                    editor.saveSpawn(player, args[3]);
                    return true;
                }
                if (args.length == 3 && args[1].equals("expand") && args[2].equals("vert")) {
                    editor.expandVert(player);
                    return true;
                }
                if (args.length == 2 && args[1].equals("savemap")) {
                    editor.saveMap(player);
                    return true;
                }
                if (args.length == 2 && (args[1].equals("pos1") || args[1].equals("pos2"))) {
                    editor.selectCorner(player, args[1].equals("pos1"), player.getLocation().add(0, -1, 0));
                    return true;
                }

                if (args.length == 2 && args[1].equals("publish")) {
                    editor.publish(player);
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    private boolean kitCommand(Player player, String[] args) {
        if (args.length == 2) {
            if (editor.editorHere(player) != null) {
                menus.open(player, "kit");
            } else {
                player.sendMessage("Откройте редактор арены.");
            }
            return true;
        }

        if (args.length > 4 || !(args[2].equals("set") || args[2].equals("reset"))) {
            return false;
        }

        editor.changeKit(player, args[2].equals("reset"), args.length == 4 ? args[3] : null);
        return true;
    }

    private boolean mapCommand(Player player, String[] args) {
        if (!player.hasPermission("spleef.admin")) {
            player.sendMessage("Требуется право spleef.admin.");
            return true;
        }

        if (args.length == 1) {
            if (editor.editorHere(player) != null) {
                menus.open(player, "editor");
            } else {
                player.sendMessage("Выберите арену в /spleef admin.");
            }
            return true;
        }

        switch (args[1]) {
            case "kit":
                return kitCommand(player, args);

            case "pos1":
            case "pos2":
                if (args.length != 2) {
                    return false;
                }
                editor.selectCorner(player, args[1].equals("pos1"), player.getLocation().add(0, -1, 0));
                return true;

            case "save":
                if (args.length != 2) {
                    return false;
                }
                editor.saveMap(player);
                return true;

            case "exit":
                if (args.length != 2) {
                    return false;
                }
                if (editor.editorHere(player) != null) {
                    menus.open(player, "discard-map");
                }
                return true;

            case "expand":
                if (args.length == 3 && args[2].equals("vert")) {
                    editor.expandVert(player);
                    return true;
                }
                if (args.length == 4 && List.of("x", "y", "z").contains(args[2])) {
                    try {
                        editor.expandMap(player, args[2], Integer.parseInt(args[3]));
                        return true;
                    } catch (NumberFormatException ignored) {
                        player.sendMessage("Укажите число блоков, например /spleef map expand x 2.");
                        return true;
                    }
                }

                player.sendMessage("Используйте /spleef map expand vert или /spleef map expand <x|y|z> <блоки>.");
                return true;
            default:
                return false;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 0) {
            return List.of();
        }

        List<String> options = List.of();
        boolean admin = sender.hasPermission("spleef.admin");

        if (args.length == 1) {
            options = admin ? List.of("join", "leave", "top", "party", "admin", "map")
                    : List.of("join", "leave", "top", "party");
        } else if (args[0].equals("join")) {
            if (args.length == 2) {
                options = Matchmaking.MODES;
            }
            if (args.length == 3) {
                options = new ArrayList<>();
                for (Arena arena : catalog.all()) {
                    if (arena.enabled && arena.layouts.values().stream().anyMatch(layout -> Matchmaking.fits(layout, args[1]))) {
                        options.add(arena.id);
                    }
                }
            }
        } else if (args[0].equals("map") && admin) {
            if (args.length == 2) {
                options = List.of("pos1", "pos2", "expand", "save", "exit", "kit");
            } else if (args.length == 3 && args[1].equals("expand")) {
                options = List.of("vert", "x", "y", "z");
            } else if (args.length == 3 && args[1].equals("kit")) {
                options = List.of("set", "reset");
            } else if (args.length == 4 && args[1].equals("kit") && sender instanceof Player) {
                ArenaEditor.Editor editing = editor.editorHere((Player) sender);
                if (editing != null) {
                    options = new ArrayList<>(editing.getLayout().sides.keySet());
                }
            }
        } else if (args[0].equals("admin") && admin) {
            if (args.length == 2) {
                options = List.of("create", "edit", "spawn", "pos1", "pos2", "expand", "savemap", "publish", "reload", "menu", "messages");
            } else if (args.length == 3 && args[1].equals("expand")) {
                options = List.of("vert");
            } else if (args.length == 3 && (args[1].equals("menu") || args[1].equals("messages"))) {
                options = List.of("reload");
            } else if (args.length == 3 && args[1].equals("edit")) {
                options = new ArrayList<>(catalog.ids());
            } else if (args.length == 3 && args[1].equals("reload")) {
                Set<String> ids = new LinkedHashSet<>(catalog.ids());
                ConfigurationSection catalog = plugin.getConfig().getConfigurationSection("arenas");
                if (catalog != null) {
                    ids.addAll(catalog.getKeys(false));
                }
                options = new ArrayList<>(ids);
            } else if (args.length == 4 && args[1].equals("edit")) {
                Arena arena = catalog.find(args[2]);
                if (arena != null) {
                    options = new ArrayList<>(arena.layouts.keySet());
                }
            } else if (args.length == 3 && args[1].equals("spawn")) {
                options = List.of("set");
            } else if (args.length == 4 && args[1].equals("spawn") && args[2].equals("set") && sender instanceof Player) {
                ArenaEditor.Editor editing = editor.session(((Player) sender).getUniqueId());
                if (editing != null) {
                    options = editing.getLayout().slots();
                }
            }
        }

        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                matches.add(option);
            }
        }
        return matches;
    }

}
