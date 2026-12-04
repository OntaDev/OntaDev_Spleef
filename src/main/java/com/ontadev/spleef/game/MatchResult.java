package com.ontadev.spleef.game;

import com.ontadev.libs.message.Message;
import com.ontadev.libs.message.Placeholders;
import com.ontadev.spleef.progress.ProgressService.RatingChange;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.configuration.ConfigurationSection;

@RequiredArgsConstructor
final class MatchResult {
    enum Outcome {
        WIN, LOSS, DRAW
    }

    private final Outcome outcome;
    private final Integer place;
    private final int snow;
    private final RatingChange rating;

    Component message(ConfigurationSection settings, String mode, String arenaId, String arenaName, String winners) {
        boolean ranked = "ranked".equals(mode);
        String path = ranked ? "ranked." : "casual.";
        String label = settings.getString(path + "outcomes." + outcome.name().toLowerCase(Locale.ROOT), "");
        Placeholders values = Placeholders.of("outcome", label)
                .add("arena", arenaId).add("arena_name", arenaName)
                .add("mode", mode).add("snow", snow)
                .add("place", place == null ? "" : place.toString()).add("winners", winners);
        if (ranked && rating != null) {
            addRating(values);
        }

        List<Component> lines = new ArrayList<>();
        boolean ratingNoticeAdded = false;
        for (String line : settings.getStringList(path + "lines")) {
            if ((place == null && line.contains("<place>")) || (winners.isEmpty() && line.contains("<winners>"))) {
                continue;
            }

            if ((!ranked || rating == null) && usesRating(line)) {
                if (ranked && !ratingNoticeAdded) {
                    String unavailable = settings.getString(path + "rating-unavailable", "");
                    if (!unavailable.isBlank()) {
                        lines.add(render(unavailable, values));
                    }
                    ratingNoticeAdded = true;
                }
                continue;
            }

            lines.add(render(line, values));
        }

        String join = "/spleef join " + mode;
        List<Component> buttons = new ArrayList<>();
        addButton(buttons, settings, path + "buttons.repeat.", values, join + " " + arenaId);
        addButton(buttons, settings, path + "buttons.new-game.", values, join);
        if (!buttons.isEmpty()) {
            lines.add(Component.join(Component.space(), buttons));
        }
        return Component.join(Component.newline(), lines);
    }

    private void addRating(Placeholders values) {
        int delta = rating.after - rating.before;
        String color = delta > 0 ? "<#55E6A5>" : delta < 0 ? "<#FF766D>" : "<gray>";
        String signedDelta = delta > 0 ? "+" + delta : Integer.toString(delta);
        values.add("before", rating.before).add("after", rating.after)
                .add("delta", signedDelta).add("delta_color", color);
    }

    private static boolean usesRating(String line) {
        return line.contains("<before>") || line.contains("<after>")
                || line.contains("<delta>") || line.contains("<delta_color>");
    }

    private static void addButton(List<Component> buttons, ConfigurationSection settings, String path,
                                  Placeholders values, String command) {
        String label = settings.getString(path + "label", "");
        if (label.isBlank()) {
            return;
        }

        Component button = render(label, values).clickEvent(ClickEvent.runCommand(command));
        String hover = settings.getString(path + "hover", "");
        if (!hover.isBlank()) {
            button = button.hoverEvent(HoverEvent.showText(render(hover, values)));
        }
        buttons.add(button);
    }

    private static Component render(String template, Placeholders values) {
        return Objects.requireNonNullElse(new Message(template).getFirstComponentParsed(values), Component.empty());
    }
}
