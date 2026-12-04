package com.ontadev.spleef.player;

import java.util.Arrays;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class PlayerState {
    final Location location;
    final ItemStack[] inventory;
    final GameMode mode;
    final boolean flying, flight;
    final int food, fire, heldSlot;
    final float saturation, exhaustion;
    final double health;

    PlayerState(Player player) {
        location = player.getLocation();

        inventory = Arrays.stream(player.getInventory().getContents())
                .map(item -> item == null ? null : item.clone()).toArray(ItemStack[]::new);

        mode = player.getGameMode();
        flying = player.isFlying();
        flight = player.getAllowFlight();

        food = player.getFoodLevel();
        fire = player.getFireTicks();
        heldSlot = player.getInventory().getHeldItemSlot();
        health = player.getHealth();
        saturation = player.getSaturation();
        exhaustion = player.getExhaustion();
    }

    PlayerState(ConfigurationSection backup) {
        World world = Bukkit.getWorld(UUID.fromString(backup.getString("world-id", "")));
        if (world == null) {
            world = Bukkit.getWorld(backup.getString("world", ""));
        }
        location = new Location(world, backup.getDouble("x"), backup.getDouble("y"), backup.getDouble("z"),
                (float) backup.getDouble("yaw"), (float) backup.getDouble("pitch"));

        int slots = backup.getInt("slots");
        if (slots != 41) {
            throw new IllegalArgumentException("Некорректный размер сохранённого инвентаря");
        }
        inventory = new ItemStack[slots];
        for (int slot = 0; slot < slots; slot++) {
            String path = "items." + slot;
            inventory[slot] = backup.getItemStack(path);
            if (backup.contains(path) && inventory[slot] == null) {
                throw new IllegalArgumentException("Не удалось прочитать предмет " + slot);
            }
        }

        mode = GameMode.valueOf(backup.getString("mode", ""));
        flying = backup.getBoolean("flying");
        flight = backup.getBoolean("flight");
        food = backup.getInt("food");
        fire = backup.getInt("fire");
        heldSlot = backup.getInt("held-slot", -1);
        health = backup.getDouble("health");
        saturation = (float) backup.getDouble("saturation");
        exhaustion = (float) backup.getDouble("exhaustion");

        if (heldSlot < 0 || heldSlot > 8 || !Double.isFinite(health) || health <= 0) {
            throw new IllegalArgumentException("Некорректное состояние игрока");
        }
    }

    void write(ConfigurationSection backup) {
        backup.set("world", location.getWorld().getName());
        backup.set("world-id", location.getWorld().getUID().toString());
        backup.set("x", location.getX());
        backup.set("y", location.getY());
        backup.set("z", location.getZ());
        backup.set("yaw", location.getYaw());
        backup.set("pitch", location.getPitch());

        backup.set("slots", inventory.length);
        for (int slot = 0; slot < inventory.length; slot++) {
            if (inventory[slot] != null) {
                backup.set("items." + slot, inventory[slot]);
            }
        }

        backup.set("mode", mode.name());
        backup.set("flying", flying);
        backup.set("flight", flight);

        backup.set("food", food);
        backup.set("fire", fire);
        backup.set("held-slot", heldSlot);

        backup.set("health", health);
        backup.set("saturation", saturation);
        backup.set("exhaustion", exhaustion);
    }

    public static void clearInventory(Player player) {
        player.getInventory().setContents(new ItemStack[player.getInventory().getContents().length]);
        player.getInventory().setHeldItemSlot(0);
    }

    void restore(Player player) {
        player.closeInventory();
        player.getInventory().setContents(inventory);
        player.getInventory().setHeldItemSlot(heldSlot);

        player.setGameMode(mode);
        player.setAllowFlight(flight);
        player.setFlying(flying && flight);

        player.setFoodLevel(food);
        player.setFireTicks(fire);
        player.setHealth(Math.min(health, player.getMaxHealth()));
        player.setSaturation(saturation);
        player.setExhaustion(exhaustion);
    }
}
