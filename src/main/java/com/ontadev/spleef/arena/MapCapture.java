package com.ontadev.spleef.arena;

import com.ontadev.libs.multiverse.model.BlockPosition;
import com.ontadev.libs.multiverse.model.CuboidRegion;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class MapCapture {
    static final int MAX_BLOCKS = 262_144;
    private static final int BLOCKS_PER_TICK = 1024;

    private final CuboidRegion region;
    private final Map<String, Integer> palette = new LinkedHashMap<>();
    private final ByteArrayOutputStream blocks = new ByteArrayOutputStream();
    private int index;

    boolean readBatch(World world) {
        BlockPosition min = region.getMin();
        int width = region.getWidth(), length = region.getLength();
        long volume = region.getVolume();
        int end = (int) Math.min(index + BLOCKS_PER_TICK, volume);

        while (index < end) {
            Block block = world.getBlockAt(min.getX() + index % width,
                    min.getY() + index / (width * length), min.getZ() + index / width % length);
            if (!block.getType().isAir() && block.getState() instanceof TileState) {
                throw new IllegalArgumentException("Уберите блок с данными: " + block.getX()
                        + ", " + block.getY() + ", " + block.getZ());
            }

            int state = palette.computeIfAbsent(block.getBlockData().getAsString(), key -> palette.size());
            while ((state & ~127) != 0) {
                blocks.write((state & 127) | 128);
                state >>>= 7;
            }
            blocks.write(state);
            index++;
        }

        return index == volume;
    }

    void write(Path destination, int dataVersion) throws IOException {
        Files.createDirectories(destination.getParent());
        Path temporary = Files.createTempFile(destination.getParent(), "capture-", ".tmp");

        try {
            try (DataOutputStream nbt = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(temporary)))) {
                tag(nbt, 10, "Schematic");
                integer(nbt, "Version", 2);
                integer(nbt, "DataVersion", dataVersion);

                dimension(nbt, "Width", region.getWidth());
                dimension(nbt, "Height", region.getHeight());
                dimension(nbt, "Length", region.getLength());

                tag(nbt, 10, "Palette");
                for (Map.Entry<String, Integer> state : palette.entrySet()) {
                    integer(nbt, state.getKey(), state.getValue());
                }
                nbt.writeByte(0);

                tag(nbt, 7, "BlockData");
                nbt.writeInt(blocks.size());
                blocks.writeTo(nbt);
                nbt.writeByte(0);
            }

            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void integer(DataOutputStream output, String name, int value) throws IOException {
        tag(output, 3, name);
        output.writeInt(value);
    }

    private static void dimension(DataOutputStream output, String name, int value) throws IOException {
        tag(output, 2, name);
        output.writeShort(value);
    }

    private static void tag(DataOutputStream output, int type, String name) throws IOException {
        output.writeByte(type);
        output.writeUTF(name);
    }
}
