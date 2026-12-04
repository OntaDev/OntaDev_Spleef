package com.ontadev.spleef.game;

import com.ontadev.libs.ioc.annotation.lifecycle.PostConstruct;
import com.ontadev.libs.ioc.annotation.stereotype.Service;
import com.ontadev.libs.message.Message;
import com.ontadev.libs.message.Placeholders;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

@Service
@RequiredArgsConstructor
public final class MatchMessages {
    private static final String FILE_NAME = "messages.yml";
    private static final Title.Times COUNTDOWN_TIMES = Title.Times.of(Duration.ZERO, Duration.ofSeconds(1), Duration.ZERO);
    private static final Title.Times START_TIMES = Title.Times.of(Duration.ZERO, Duration.ofSeconds(1), Duration.ofMillis(250));

    private static final List<String> LEGACY_CASUAL_LINES = List.of("", "",
            "<dark_aqua>Spleef <dark_gray>· <outcome>",
            "<gray>Место: <white><place>",
            "<gray>Победители: <gold><winners>", "", "");

    private static final List<String> LEGACY_RANKED_LINES = List.of("", "",
            "<gold>Рейтинговая дуэль <dark_gray>· <outcome>",
            "<gray>Победители: <gold><winners>",
            "<gray>Рейтинг: <white><before> <gray>→ <white><after> <delta_color>(<delta>)", "", "");

    private final JavaPlugin plugin;
    private YamlConfiguration defaults;
    private YamlConfiguration settings;

    @PostConstruct
    private void load() throws IOException, InvalidConfigurationException {
        defaults = new YamlConfiguration();
        try (Reader resource = new InputStreamReader(
                Objects.requireNonNull(plugin.getResource(FILE_NAME)), StandardCharsets.UTF_8)) {
            defaults.load(resource);
        }
        settings = defaults;

        if (!new File(plugin.getDataFolder(), FILE_NAME).exists()) {
            plugin.saveResource(FILE_NAME, false);
        }
        reload();
    }

    public boolean reload() {
        YamlConfiguration loaded = new YamlConfiguration();
        try {
            loaded.load(new File(plugin.getDataFolder(), FILE_NAME));
        } catch (IOException | InvalidConfigurationException failure) {
            plugin.getLogger().log(Level.WARNING, "Не удалось загрузить " + FILE_NAME, failure);
            return false;
        }

        useNewDefaultLines(loaded);
        loaded.setDefaults(defaults);
        settings = loaded;
        return true;
    }

    static void useNewDefaultLines(YamlConfiguration loaded) {
        // Подменяем только старые шаблоны без правок и не переписываем messages.yml.
        if (loaded.getStringList("casual.lines").equals(LEGACY_CASUAL_LINES)) {
            loaded.set("casual.lines", null);
        }
        if (loaded.getStringList("ranked.lines").equals(LEGACY_RANKED_LINES)) {
            loaded.set("ranked.lines", null);
        }
    }

    YamlConfiguration settings() {
        return settings;
    }

    Title countdownTitle(int seconds, String side) {
        boolean starting = seconds == 0;
        String title = Objects.requireNonNullElse(settings.getString("countdown.titles." + seconds), "<seconds>");
        String subtitle = settings.getString(starting ? "countdown.start-subtitle" : "countdown.subtitle");
        Placeholders placeholders = new Placeholders()
                .add("seconds", seconds)
                .add("side", Objects.requireNonNullElse(side, ""));

        return Title.title(
                parse(title, placeholders),
                parse(subtitle, placeholders),
                starting ? START_TIMES : COUNTDOWN_TIMES);
    }

    private static Component parse(String template, Placeholders placeholders) {
        return Objects.requireNonNullElse(
                new Message(Objects.requireNonNullElse(template, "")).getFirstComponentParsed(placeholders),
                Component.empty());
    }
}
