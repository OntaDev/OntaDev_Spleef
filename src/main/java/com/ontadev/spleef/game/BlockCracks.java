package com.ontadev.spleef.game;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.wrappers.BlockPosition;
import com.ontadev.libs.ioc.PluginIoC;
import com.ontadev.libs.ioc.annotation.lifecycle.PostConstruct;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

@Component
@RequiredArgsConstructor
public final class BlockCracks {
    private static final int VIEW_DISTANCE_SQUARED = 64 * 64;

    private final JavaPlugin plugin;
    private final PluginIoC ioc;
    private ProtocolPackets packets;

    @PostConstruct
    private void connect() {
        if (plugin.getServer().getPluginManager().isPluginEnabled("ProtocolLib")) {
            packets = ProtocolPackets.from(ioc);
        }
    }

    void show(Block block, int sourceId, int stage, List<Player> viewers) {
        if (packets != null) {
            packets.send(block, sourceId, stage, viewers);
        }
    }

    @RequiredArgsConstructor
    private static final class ProtocolPackets {
        private final ProtocolManager manager;

        static ProtocolPackets from(PluginIoC ioc) {
            ProtocolManager manager = ioc.getContainer().getIfExists(ProtocolManager.class);
            return manager == null ? null : new ProtocolPackets(manager);
        }

        void send(Block block, int sourceId, int stage, List<Player> viewers) {
            Location position = block.getLocation();
            PacketContainer packet = null;
            for (Player viewer : viewers) {
                if (viewer.getWorld() != block.getWorld()
                        || (stage >= 0 && viewer.getLocation().distanceSquared(position) > VIEW_DISTANCE_SQUARED)) {
                    continue;
                }

                if (packet == null) {
                    // Двухаргументный sendBlockDamage в 1.16 использует один ID на все блоки игрока.
                    packet = manager.createPacket(PacketType.Play.Server.BLOCK_BREAK_ANIMATION);
                    packet.getIntegers().write(0, sourceId).write(1, stage);
                    packet.getBlockPositionModifier().write(0, new BlockPosition(block.getX(), block.getY(), block.getZ()));
                }
                manager.sendServerPacket(viewer, packet, false);
            }
        }
    }
}
