package com.ontadev.spleef.arena;

import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.item.ItemModel;
import com.ontadev.libs.message.Message;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

@Component
public final class EditorTools {
    public static final String MENU = "menu";
    public static final String CORNERS = "corners";

    private final NamespacedKey key;

    public EditorTools(Plugin plugin) {
        key = new NamespacedKey(plugin, "arena_editor_tool");
    }

    public void give(Player player) {
        ItemStack menu = tool(Material.COMPASS, MENU,
                new Message("<aqua>Меню редактора арены"),
                new Message(
                        "<gray>Нажмите ПКМ, чтобы открыть редактор.",
                        "<white>Здесь можно сохранить карту, настроить спавны",
                        "<white>или выйти из редактора."
                ));

        ItemStack rod = tool(Material.BLAZE_ROD, CORNERS,
                new Message("<gold>Жезл выделения карты"),
                new Message(
                        "<gray>Отметьте два противоположных угла области.",
                        "<yellow>ЛКМ <white>⸺ первая точка",
                        "<yellow>ПКМ <white>⸺ вторая точка",
                        " ",
                        "<gray>На всю высоту: <white>/spleef map expand vert"
                ));

        player.getInventory().setItem(7, menu);
        player.getInventory().setItem(8, rod);
    }

    public String type(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private ItemStack tool(Material material, String type, Message name, Message lore) {
        ItemStack item = ItemModel.builder()
                .material(material)
                .name(name)
                .lore(lore)
                .build()
                .toItemStack();

        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, type);

        item.setItemMeta(meta);

        return item;
    }
}
