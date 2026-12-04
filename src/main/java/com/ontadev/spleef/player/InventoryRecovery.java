package com.ontadev.spleef.player;

import com.ontadev.libs.ioc.annotation.stereotype.Component;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

@Component
public final class InventoryRecovery {
    private final Path directory;
    private final NamespacedKey receipt;

    public InventoryRecovery(JavaPlugin plugin) {
        directory = plugin.getDataFolder().toPath().resolve("inventory-recovery");
        receipt = new NamespacedKey(plugin, "inventory_recovery_receipt");
    }

    boolean hasRecord(Player player) {
        // Indeterminate filesystem errors must go through recovery and fail closed.
        return !Files.notExists(record(player));
    }

    PlayerState begin(Player player) throws IOException {
        Path record = record(player);
        if (!Files.notExists(record)) {
            throw new IOException("Существует незавершённое восстановление инвентаря");
        }
        if (player.isDead()) {
            throw new IOException("Игрок должен возродиться перед входом на арену");
        }

        PlayerState state = new PlayerState(player);
        YamlConfiguration backup = new YamlConfiguration();
        backup.set("version", 1);
        backup.set("player", player.getUniqueId().toString());
        backup.set("receipt", UUID.randomUUID().toString());
        state.write(backup);

        Files.createDirectories(directory);
        force(directory.getParent());
        Path temporary = Files.createTempFile(directory, "record-", ".tmp");

        try {
            backup.save(temporary.toFile());
            force(temporary);
            Files.move(temporary, record, StandardCopyOption.ATOMIC_MOVE);
            force(directory);
        } finally {
            Files.deleteIfExists(temporary);
        }

        return state;
    }

    boolean alreadyRestored(Player player) throws Exception {
        YamlConfiguration backup = read(player);
        return token(backup).equals(player.getPersistentDataContainer().get(receipt, PersistentDataType.STRING));
    }

    PlayerState state(Player player) throws Exception {
        return new PlayerState(read(player));
    }

    void commit(Player player) throws Exception {
        String token = token(read(player));
        player.getPersistentDataContainer().set(receipt, PersistentDataType.STRING, token);
        player.saveData();

        Path data = Bukkit.getWorlds().get(0).getWorldFolder().toPath()
                .resolve("playerdata").resolve(player.getUniqueId() + ".dat");
        // Bukkit does not return the result of its save. Check the receipt in the file it wrote.
        try (GZIPInputStream input = new GZIPInputStream(Files.newInputStream(data))) {
            if (!new String(input.readAllBytes(), StandardCharsets.ISO_8859_1).contains(token)) {
                throw new IOException("В данных игрока отсутствует отметка о восстановлении");
            }
        }

        force(data);
        force(data.getParent());

        Files.delete(record(player));
        force(directory);
    }

    private YamlConfiguration read(Player player) throws Exception {
        YamlConfiguration backup = new YamlConfiguration();
        backup.load(record(player).toFile());

        if (backup.getInt("version") != 1 || !player.getUniqueId().toString().equals(backup.getString("player"))) {
            throw new IOException("Некорректная запись восстановления");
        }
        return backup;
    }

    private static String token(YamlConfiguration backup) {
        return UUID.fromString(backup.getString("receipt", "")).toString();
    }

    private Path record(Player player) {
        return directory.resolve(player.getUniqueId() + ".yml");
    }

    private static void force(Path path) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }
}
