package com.ontadev.spleef.arena;

import com.ontadev.libs.multiverse.model.BlockPosition;
import com.ontadev.libs.multiverse.model.CuboidRegion;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

final class ArenaConfig {
    private ArenaConfig() {}

    static Arena read(String id, ConfigurationSection config) {
        String schematic = config.getString("schematic");
        if (schematic == null && !config.getBoolean("generated")) {
            throw new IllegalArgumentException("Укажите schematic или generated: true");
        }

        BlockPosition offset = new BlockPosition(config.getInt("offset.x"), config.getInt("offset.y", 64),
                config.getInt("offset.z"));
        CuboidRegion floor = readFloor(config, offset);
        Set<Material> materials = readMaterials(config);

        int y = floor.getMin().getY();
        if (schematic == null && (floor.getWidth() > 64 || floor.getLength() > 64
                || y < 5 || y > 250)) {
            throw new IllegalArgumentException("Некорректный размер или высота лавовой арены");
        }

        return Arena.builder()
                .id(id)
                .schematic(schematic)
                .description(readDescription(config))
                .revision(config.getInt("revision", 1))
                .enabled(config.getBoolean("enabled", true))
                .offset(offset)
                .floor(floor)
                .eliminateY(offset.getY() + config.getDouble("eliminate-y", -5))
                .firstRingSeconds(readShrinkSeconds(config, "first-ring", 1))
                .ringPeriodSeconds(readShrinkSeconds(config, "ring-period", 1))
                .ringWarningSeconds(readShrinkSeconds(config, "warning", 0))
                .materials(materials)
                .layouts(readLayouts(requiredSection(config, "layouts")))
                .spawns(readSpawns(config.getConfigurationSection("spawns")))
                .source(values(config))
                .build();
    }

    static boolean matches(Arena arena, ConfigurationSection config) {
        return arena.source.equals(values(config));
    }

    private static Integer readShrinkSeconds(ConfigurationSection config, String key, int minimum) {
        String path = "shrink." + key;
        if (!config.contains(path)) {
            return null;
        }

        int seconds = config.getInt(path);
        if (!config.isInt(path) || seconds < minimum) {
            throw new IllegalArgumentException(path + " должен быть целым числом от " + minimum);
        }
        return seconds;
    }

    private static Map<String, Object> values(ConfigurationSection section) {
        Map<String, Object> values = section.getValues(true);
        values.values().removeIf(ConfigurationSection.class::isInstance);
        values.replaceAll((key, value) -> value instanceof List<?> ? List.copyOf((List<?>) value) : value);
        return values;
    }

    private static List<String> readDescription(ConfigurationSection config) {
        if (config.isList("description")) {
            return config.getStringList("description");
        }
        String line = config.getString("description");
        return line == null || line.isBlank() ? List.of() : List.of(line);
    }

    private static CuboidRegion readFloor(ConfigurationSection config, BlockPosition offset) {
        int y = offset.getY() + config.getInt("floor.y");
        return new CuboidRegion(
                new BlockPosition(offset.getX() + config.getInt("floor.min-x"), y,
                        offset.getZ() + config.getInt("floor.min-z")),
                new BlockPosition(offset.getX() + config.getInt("floor.max-x"), y,
                        offset.getZ() + config.getInt("floor.max-z")));
    }

    private static Set<Material> readMaterials(ConfigurationSection config) {
        if (!List.of(Material.SNOW_BLOCK.name()).equals(config.getStringList("materials"))) {
            throw new IllegalArgumentException("Для пола Spleef укажите materials: [SNOW_BLOCK]");
        }

        return Set.of(Material.SNOW_BLOCK);
    }

    private static Map<String, ArenaLayout> readLayouts(ConfigurationSection config) {
        Map<String, ArenaLayout> layouts = new LinkedHashMap<>();
        for (String id : config.getKeys(false)) {
            ConfigurationSection layout = requiredSection(config, id);
            ConfigurationSection spawns = requiredSection(layout, "spawns");
            Map<String, List<String>> sides = new LinkedHashMap<>();
            for (String side : spawns.getKeys(false)) {
                sides.put(side, spawns.getStringList(side));
            }
            layouts.put(id, new ArenaLayout(id, layout.getString("mode", ""), layout.getInt("players"), sides));
        }
        return layouts;
    }

    private static Map<String, ArenaSpawn> readSpawns(ConfigurationSection config) {
        Map<String, ArenaSpawn> spawns = new LinkedHashMap<>();

        if (config == null) {
            return spawns;
        }

        for (String id : config.getKeys(false)) {
            ConfigurationSection point = requiredSection(config, id);
            spawns.put(id, new ArenaSpawn(point.getDouble("x"), point.getDouble("y"), point.getDouble("z"),
                    (float) point.getDouble("yaw"), (float) point.getDouble("pitch")));
        }
        return spawns;
    }

    private static ConfigurationSection requiredSection(ConfigurationSection parent, String key) {
        ConfigurationSection section = parent.getConfigurationSection(key);
        if (section == null) {
            throw new IllegalArgumentException("Отсутствует раздел " + parent.getCurrentPath() + "." + key);
        }
        return section;
    }
}
