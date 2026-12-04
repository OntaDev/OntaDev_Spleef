package com.ontadev.spleef.game;

import com.ontadev.libs.ioc.annotation.stereotype.Component;
import lombok.RequiredArgsConstructor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

@Component
@RequiredArgsConstructor
public final class CelebrationSettings {
    private final JavaPlugin plugin;

    public int seconds() {
        return Math.max(0, Math.min(60, plugin.getConfig().getInt("celebration-seconds", 5)));
    }

    public void change(Player player, int amount, boolean reset) {
        if (!player.hasPermission("spleef.admin")) {
            return;
        }

        plugin.reloadConfig();
        int seconds = reset ? 5 : Math.max(0, Math.min(60, seconds() + amount));
        plugin.getConfig().set("celebration-seconds", seconds);
        plugin.saveConfig();

        player.sendMessage(seconds == 0 ? "Салют отключён." : "Празднование длится " + seconds + " с.");
    }
}
