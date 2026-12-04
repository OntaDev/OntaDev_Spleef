package com.ontadev.spleef.runtime;

import com.ontadev.libs.ioc.annotation.lifecycle.Shutdown;
import com.ontadev.libs.ioc.annotation.stereotype.Component;
import com.ontadev.libs.multiverse.service.WorldService;
import com.ontadev.spleef.arena.ArenaEditor;
import com.ontadev.spleef.game.MatchService;
import com.ontadev.spleef.game.Matchmaking;
import com.ontadev.spleef.menu.MenuService;
import com.ontadev.spleef.progress.ProgressService;
import lombok.RequiredArgsConstructor;
import org.bukkit.plugin.java.JavaPlugin;

/** Единственная точка остановки: порядок важен, поэтому хуки сведены в один метод. */
@Component
@RequiredArgsConstructor
public final class SpleefShutdown {
    private final JavaPlugin plugin;
    private final WorldService worlds;
    private final MatchService matches;
    private final ArenaEditor editor;
    private final MenuService menus;
    private final ProgressService ratings;
    private final Matchmaking matchmaking;

    @Shutdown
    private void stop() {
        try {
            matches.stop();
            editor.closeAll();
            menus.stop();

            worlds.deleteAll(plugin);
        } finally {
            ratings.close();
        }

        matchmaking.reportWaitTimes();
    }
}
