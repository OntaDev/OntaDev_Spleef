package com.ontadev.spleef.arena;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bukkit.Location;
import org.bukkit.World;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class ArenaSpawn {
    final double x, y, z;
    final float yaw, pitch;

    public Location at(Arena arena, World world) {
        return new Location(world, x + arena.offset.getX(), y + arena.offset.getY(),
                z + arena.offset.getZ(), yaw, pitch);
    }

    static ArenaSpawn from(Arena arena, Location location) {
        return new ArenaSpawn(location.getX() - arena.offset.getX(), location.getY() - arena.offset.getY(),
                location.getZ() - arena.offset.getZ(), location.getYaw(), location.getPitch());
    }
}
