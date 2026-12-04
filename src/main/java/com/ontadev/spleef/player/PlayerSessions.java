package com.ontadev.spleef.player;

import com.ontadev.libs.ioc.Provider;
import com.ontadev.libs.ioc.annotation.lifecycle.PostConstruct;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.spleef.arena.ArenaEditor;
import com.ontadev.spleef.game.Match;
import com.ontadev.spleef.game.MatchService;
import com.ontadev.spleef.game.Matchmaking;
import java.util.UUID;
import java.util.logging.Level;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

@Component
@RequiredArgsConstructor
public final class PlayerSessions {
    private final JavaPlugin plugin;
    private final InventoryRecovery recovery;

    private final Provider<MatchService> matches;
    private final Provider<ArenaEditor> editor;
    private final Provider<Matchmaking> matchmaking;

    public void leave(Player player) {
        UUID id = player.getUniqueId();
        matchmaking.get().cancel(id);

        Match match = matches.get().matchFor(id);
        if (match != null) {
            match.leave(player);
        }

        editor.get().closeEditor(player);
    }

    public boolean isProtectedWorld(World world) {
        return matches.get().matchIn(world) != null || editor.get().owns(world);
    }

    @PostConstruct
    private void recoverOnlinePlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            recoverAtLogin(player);
        }
    }

    public PlayerState backupInventory(Player player) {
        try {
            return recovery.begin(player);
        } catch (Exception failure) {
            plugin.getLogger().log(Level.SEVERE, "Не удалось создать резервную копию инвентаря " + player.getUniqueId(), failure);
            throw new IllegalStateException("Не удалось сохранить обычный инвентарь. Вход на арену отменён.", failure);
        }
    }

    public boolean restore(Player player, PlayerState state, World arena) {
        if (!returnToNormalWorld(player, state, arena)) {
            recoveryFailed(player, new IllegalStateException("Не удалось вернуть игрока в обычный мир"));
            return false;
        }

        return restoreInventory(player, state);
    }

    private boolean returnToNormalWorld(Player player, PlayerState state, World arena) {
        World original = state.location.getWorld();
        if (original != null && original != arena && !isProtectedWorld(original) && player.teleport(state.location)) {
            return true;
        }
        if (original != null && player.getWorld() != arena && !isProtectedWorld(player.getWorld())) {
            return true;
        }

        for (World world : Bukkit.getWorlds()) {
            if (world != arena && !isProtectedWorld(world) && player.teleport(world.getSpawnLocation())) {
                return true;
            }
        }
        return false;
    }

    public boolean restoreInventory(Player player, PlayerState state) {
        try {
            state.restore(player);
            recovery.commit(player);
            return true;
        } catch (Exception failure) {
            recoveryFailed(player, failure);
            return false;
        }
    }

    public void recoverAtLogin(Player player) {
        if (!recovery.hasRecord(player)) {
            return;
        }

        try {
            if (recovery.alreadyRestored(player)) {
                recovery.commit(player);
                return;
            }

            PlayerState state = recovery.state(player);
            if (restore(player, state, null)) {
                plugin.getLogger().info("Аварийный инвентарь восстановлен для " + player.getUniqueId());
            }
        } catch (Exception failure) {
            recoveryFailed(player, failure);
        }
    }

    private void recoveryFailed(Player player, Exception failure) {
        plugin.getLogger().log(Level.SEVERE, "Не удалось подтвердить восстановление инвентаря " + player.getUniqueId(), failure);

        if (!player.isOnline() || !plugin.isEnabled()) {
            return;
        }

        // Квит-хук сам может завершать восстановление. Не входим в него рекурсивно.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && recovery.hasRecord(player)) {
                player.kickPlayer("Инвентарь ожидает восстановления. Обратитесь к администратору.");
            }
        });
    }
}
