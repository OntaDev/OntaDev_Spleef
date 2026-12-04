package com.ontadev.spleef.menu;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

public final class MenuSettings {
    private static final List<String> BUTTONS = List.of("quick", "mode", "arenas", "top", "profile", "search", "admin", "ranked");
    private final YamlConfiguration config;
    private final Map<String, Button> buttons = new HashMap<>();
    final boolean fill, frame, opening, snow;
    final Material background, border, trail, highlight, snowball, snowTrail;
    final int period, snowCount;

    public MenuSettings(YamlConfiguration config) {
        this.config = config;
        fill = config.getBoolean("main.background.enabled");
        frame = config.getBoolean("main.frame.enabled");
        opening = config.getBoolean("main.animation.opening");
        snow = config.getBoolean("main.animation.snow.enabled");

        background = material(config, "main.background.material");
        border = material(config, "main.frame.base");
        trail = material(config, "main.frame.trail");
        highlight = material(config, "main.frame.highlight");
        snowball = material(config, "main.animation.snow.material");
        snowTrail = material(config, "main.animation.snow.trail-material");

        period = integer(config, "main.animation.period-ticks", 2, 40);
        snowCount = integer(config, "main.animation.snow.count", 0, 12);

        Set<Integer> occupied = new HashSet<>();
        for (String id : BUTTONS) {
            String path = "main.buttons." + id;
            int slot = integer(config, path + ".slot", 0, 53);
            if (id.equals("ranked") && !config.contains(path + ".slot", true)) {
                while (occupied.contains(slot)) {
                    slot = (slot + 1) % 54;
                }
            }
            if (!occupied.add(slot)) {
                throw new IllegalArgumentException("Повторяется слот " + slot + " у кнопки " + id);
            }

            buttons.put(id, new Button(slot, material(config, path + ".material"),
                    config.isString(path + ".pulse-material") ? material(config, path + ".pulse-material") : null,
                    Objects.requireNonNull(config.getString(path + ".name"), path + ".name"), config.getStringList(path + ".lore")));
        }
    }

    String title(String screen) {
        String title = config.getString("titles." + screen);
        if (screen.equals("admin") && title != null && title.equals("Раскладки арен")) {
            return "Редактор карт";
        }
        return title == null ? "Spleef" : title;
    }

    Button button(String id) {
        return buttons.get(id);
    }

    private static Material material(YamlConfiguration config, String path) {
        String name = config.getString(path);
        Material result = name == null ? null : Material.matchMaterial(name);
        if (result == null || !result.isItem() || result.isAir() || result.isLegacy()) {
            throw new IllegalArgumentException("Некорректный материал в " + path + ": " + name);
        }
        return result;
    }

    private static int integer(YamlConfiguration config, String path, int min, int max) {
        int value = config.getInt(path);
        if (!config.isInt(path) || value < min || value > max) {
            throw new IllegalArgumentException(path + " должен быть числом от " + min + " до " + max);
        }
        return value;
    }

    static final class Button {
        final int slot;
        final Material icon, pulse;
        final String name;
        final List<String> lore;

        Button(int slot, Material icon, Material pulse, String name, List<String> lore) {
            this.slot = slot;
            this.icon = icon;
            this.pulse = pulse;
            this.name = name;
            this.lore = List.copyOf(lore);
        }
    }
}
