package com.ontadev.spleef.arena;

import com.ontadev.libs.multiverse.model.BlockPosition;
import com.ontadev.libs.multiverse.model.CuboidRegion;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Singular;
import org.bukkit.Material;

@Builder(access = AccessLevel.PACKAGE)
public final class Arena {
    public final String id;
    public final String schematic;
    @Singular("descriptionLine")
    public final List<String> description;
    public final int revision;
    public final boolean enabled;

    public final BlockPosition offset;
    public final CuboidRegion floor;
    public final double eliminateY;
    public final Integer firstRingSeconds;
    public final Integer ringPeriodSeconds;
    public final Integer ringWarningSeconds;
    @Singular("material")
    public final Set<Material> materials;
    @Singular("layout")
    public final Map<String, ArenaLayout> layouts;
    @Singular("spawn")
    public final Map<String, ArenaSpawn> spawns;

    @Singular("sourceEntry")
    final Map<String, Object> source;

    public CuboidRegion matchFloor() {
        BlockPosition min = floor.getMin();
        BlockPosition max = floor.getMax();
        return new CuboidRegion(new BlockPosition(min.getX() - 1, min.getY(), min.getZ() - 1),
                new BlockPosition(max.getX() + 1, max.getY(), max.getZ() + 1));
    }

}
