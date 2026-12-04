package com.ontadev.spleef.arena;

import com.ontadev.libs.multiverse.model.BlockPosition;
import java.util.Random;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;

final class LavaArenaGenerator extends ChunkGenerator {
    static final int LAVA_DEPTH = 4;
    private static final int MARGIN = 2;
    private final BlockPosition min, max;
    private final Material floor;

    LavaArenaGenerator(Arena arena) {
        min = arena.floor.getMin();
        max = arena.floor.getMax();
        floor = arena.materials.iterator().next();
    }

    @Override
    public ChunkData generateChunkData(World world, Random random, int chunkX, int chunkZ, BiomeGrid biome) {
        ChunkData chunk = createChunkData(world);
        int startX = chunkX * 16, startZ = chunkZ * 16;
        int y = min.getY();

        for (int x = Math.max(startX, min.getX() - MARGIN); x <= Math.min(startX + 15, max.getX() + MARGIN); x++) {
            for (int z = Math.max(startZ, min.getZ() - MARGIN); z <= Math.min(startZ + 15, max.getZ() + MARGIN); z++) {
                int localX = x - startX, localZ = z - startZ;

                chunk.setBlock(localX, y - LAVA_DEPTH - 1, localZ, Material.OBSIDIAN);
                boolean rim = x == min.getX() - MARGIN || x == max.getX() + MARGIN
                        || z == min.getZ() - MARGIN || z == max.getZ() + MARGIN;
                chunk.setBlock(localX, y - LAVA_DEPTH, localZ, rim ? Material.OBSIDIAN : Material.LAVA);

                if (x >= min.getX() && x <= max.getX() && z >= min.getZ() && z <= max.getZ()) {
                    chunk.setBlock(localX, y, localZ, floor);
                }
            }
        }

        return chunk;
    }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
        return new Location(world, min.getX() + .5, min.getY() + 1, min.getZ() + .5);
    }
}
