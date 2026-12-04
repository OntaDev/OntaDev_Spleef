package com.ontadev.spleef.arena;

import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.item.ItemModel;
import com.ontadev.libs.message.Message;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

@Component
@RequiredArgsConstructor
public final class ArenaKits {
    private final JavaPlugin plugin;
    private final EditorTools tools;

    public ItemStack[] forSide(Arena arena, String mode, String side, int slots) {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection(path(arena, side));
        if (section == null) {
            section = plugin.getConfig().getConfigurationSection(path(arena, null));
        }

        ItemStack[] items = new ItemStack[slots];
        if (section != null) {
            for (int slot = 0; slot < slots; slot++) {
                ItemStack item = section.getItemStack(Integer.toString(slot));
                if (item != null && tools.type(item) == null) {
                    items[slot] = item.clone();
                }
            }
            return items;
        }

        String configured = plugin.getConfig().getString("modes." + mode + ".equipment." + side);
        Material legacy = configured == null ? null : Material.matchMaterial(configured);
        if (legacy == null || !legacy.isItem() || legacy.isAir()) {
            items[0] = defaultShovel();
        } else {
            items[0] = ItemModel.builder().material(legacy).build().toItemStack();
        }

        return items;
    }

    boolean store(Player player, Arena arena, String side) {
        Map<String, ItemStack> contents = new LinkedHashMap<>();
        ItemStack[] inventory = player.getInventory().getContents();
        for (int slot = 0; slot < inventory.length; slot++) {
            ItemStack item = inventory[slot];
            if (item != null && !item.getType().isAir() && tools.type(item) == null) {
                contents.put(Integer.toString(slot), item.clone());
            }
        }

        if (contents.isEmpty()) {
            return false;
        }

        plugin.reloadConfig();
        String path = path(arena, side);
        plugin.getConfig().set(path, null);
        plugin.getConfig().createSection(path, contents);
        plugin.saveConfig();
        return true;
    }

    void reset(Arena arena, String side) {
        plugin.reloadConfig();
        plugin.getConfig().set(path(arena, side), null);
        plugin.saveConfig();
    }

    private String path(Arena arena, String side) {
        return "match-kits." + arena.id + "." + (side == null ? "common" : "sides." + side);
    }

    private ItemStack defaultShovel() {
        ItemStack shovel = ItemModel.builder()
                .material(Material.NETHERITE_SHOVEL)
                .name(new Message("<aqua>Лопата"))
                .lore(new Message("<gray>Просто лопата"))
                .build()
                .toItemStack();

        ItemMeta meta = shovel.getItemMeta();
        meta.addEnchant(Enchantment.DIG_SPEED, 5, false);
        meta.addEnchant(Enchantment.DURABILITY, 3, false);
        meta.setUnbreakable(true);
        shovel.setItemMeta(meta);

        return shovel;
    }
}
