package com.ontadev.spleef.game;

import com.ontadev.libs.multiverse.model.CuboidRegion;
import com.ontadev.spleef.arena.Arena;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

final class ShrinkingFloor {
    private static final int TICKS_PER_SECOND = 20;
    private static final int LAST_CRACK_STAGE = 9;
    private static final int CLEAR_CRACKS = -1;

    private final World world;
    private final BlockCracks cracks;
    private final int y;
    private final int minimum;
    private final int period;
    private final long warningTicks;
    private int x1, x2, z1, z2;
    private long nextRing;
    private int ringIndex = -1;
    private int warningStage = CLEAR_CRACKS;

    ShrinkingFloor(World world, Arena arena, MatchRules rules, BlockCracks cracks) {
        this.world = world;
        this.cracks = cracks;
        minimum = rules.minimumFloor;
        period = rules.ringPeriod;
        warningTicks = rules.ringWarning * (long) TICKS_PER_SECOND;
        nextRing = rules.firstRing * (long) TICKS_PER_SECOND;

        CuboidRegion floor = arena.matchFloor();
        x1 = floor.getMin().getX();
        x2 = floor.getMax().getX();
        y = floor.getMin().getY();
        z1 = floor.getMin().getZ();
        z2 = floor.getMax().getZ();
    }

    void prepareBorder() {
        for (int index = 0; index < perimeter(); index++) {
            Block block = ringBlock(index);
            if (block.getType().isAir()) {
                block.setType(Material.SNOW_BLOCK, false);
            }
        }
    }

    int secondsUntilShrink(int tick) {
        return (int) Math.max(0, (nextRing - tick + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND);
    }

    boolean removingRing() {
        return ringIndex >= 0;
    }

    void advance(int tick, List<Player> viewers) {
        if (!canShrink()) {
            return;
        }

        long ticksLeft = nextRing - tick;
        if (ticksLeft <= 0) {
            clearWarning(viewers);
            shrink(tick);
        } else if (ticksLeft <= warningTicks) {
            int stage = (int) ((warningTicks - ticksLeft) * (LAST_CRACK_STAGE + 1) / warningTicks);
            if (stage != warningStage) {
                warningStage = stage;
                showWarning(stage, viewers);
            }
        }
    }

    boolean canBreak(Block block) {
        int x = block.getX(), z = block.getZ();
        return block.getY() == y && x >= x1 && x <= x2 && z >= z1 && z <= z2
                && block.getType() == Material.SNOW_BLOCK;
    }

    boolean canShrink() {
        return x2 - x1 - 1 >= minimum && z2 - z1 - 1 >= minimum;
    }

    private int width() {
        return x2 - x1 + 1;
    }

    private int perimeter() {
        return 2 * width() + 2 * (z2 - z1 - 1);
    }

    private Block ringBlock(int index) {
        int width = width();
        if (index < width) {
            return world.getBlockAt(x1 + index, y, z1);
        }

        if (index < 2 * width) {
            return world.getBlockAt(x1 + index - width, y, z2);
        }

        int middle = z2 - z1 - 1;
        index -= 2 * width;
        return world.getBlockAt(index < middle ? x1 : x2, y, z1 + 1 + index % middle);
    }

    void clearWarning(List<Player> viewers) {
        if (warningStage != CLEAR_CRACKS) {
            showWarning(CLEAR_CRACKS, viewers);
            warningStage = CLEAR_CRACKS;
        }
    }

    private void showWarning(int stage, List<Player> viewers) {
        for (int index = 0; index < perimeter(); index++) {
            Block block = ringBlock(index);
            if (stage == CLEAR_CRACKS || block.getType() == Material.SNOW_BLOCK) {
                cracks.show(block, -1 - index, stage, viewers);
            }
        }
    }

    private void shrink(int tick) {
        if (ringIndex < 0) {
            ringIndex = 0;
        }

        int end = Math.min(ringIndex + 128, perimeter());
        while (ringIndex < end) {
            Block block = ringBlock(ringIndex++);
            if (block.getType() == Material.SNOW_BLOCK) {
                block.setType(Material.AIR, false);
            }
        }

        if (ringIndex == perimeter()) {
            x1++;
            x2--;
            z1++;
            z2--;
            ringIndex = -1;
            nextRing = tick + period * (long) TICKS_PER_SECOND;
        }
    }

}
