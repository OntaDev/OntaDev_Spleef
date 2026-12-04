package com.ontadev.spleef;

import com.ontadev.libs.ioc.PluginIoC;
import com.ontadev.libs.plugin.OntaDev_Libs;
import com.ontadev.libs.plugin.OntaDev_Template;
import com.ontadev.libs.service.ChatInputService;
import org.bukkit.plugin.java.JavaPlugin;

public final class OntaDev_Spleef extends OntaDev_Template {

    @Override
    public void onLoad() {
        saveDefaultConfig();

        super.onLoad();
    }

    @Override
    protected void preInitializeContainer(PluginIoC ioc) {
        super.preInitializeContainer(ioc);

        OntaDev_Libs libs = JavaPlugin.getPlugin(OntaDev_Libs.class);
        ChatInputService chatInput = libs.getPluginIoC().get(ChatInputService.class);
        ioc.registerInstance(ChatInputService.class, chatInput);
    }

    @Override
    public void onPluginEnable(PluginIoC ioc) {
        // Компоненты уже созданы и инициализированы контейнером.
    }
}
