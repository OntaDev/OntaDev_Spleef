package com.ontadev.spleef.arena;

import com.ontadev.libs.multiverse.model.BlockPosition;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.World;

public final class SpawnValidator {
    private SpawnValidator() {}

    public static void validate(Arena arena, ArenaLayout layout, Map<String, ArenaSpawn> points, World world) {
        Set<BlockPosition> used = new HashSet<>();
        for (String slot : layout.slots()) {
            ArenaSpawn spawn = points.get(slot);
            if (spawn == null) {
                throw new IllegalArgumentException("Нет спавна " + slot);
            }

            validateSpawn(arena, slot, spawn, world);
            Location point = spawn.at(arena, world);
            if (!used.add(new BlockPosition(point.getBlockX(), point.getBlockY(), point.getBlockZ()))) {
                throw new IllegalArgumentException("Спавн " + slot + " совпадает с другим слотом раскладки.");
            }
        }
    }

    static void validateSpawn(Arena arena, String slot, ArenaSpawn spawn, World world) {
        Location point = spawn.at(arena, world);
        int x = point.getBlockX(), y = point.getBlockY(), z = point.getBlockZ();

        String reason;
        if (!arena.floor.contains(x, arena.floor.getMin().getY(), z)) {
            reason = "позиция за границами площадки по X/Z";
        } else if (y <= arena.floor.getMin().getY() || y >= world.getMaxHeight() - 1) {
            reason = "ноги должны быть выше уровня площадки, под потолком мира должно остаться место";
        } else if (!world.getBlockAt(x, y - 1, z).getType().isSolid()) {
            reason = "под ногами нет твёрдой опоры";
        } else if (!world.getBlockAt(x, y, z).isPassable() || !world.getBlockAt(x, y + 1, z).isPassable()) {
            reason = "блок мешает игроку на уровне ног или головы";
        } else {
            return;
        }

        throw new IllegalArgumentException("Спавн " + slot + " (" + x + ", " + y + ", " + z + "): " + reason + ".");
    }
}
