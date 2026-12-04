package com.ontadev.spleef.game;

import com.ontadev.spleef.arena.Arena;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bukkit.configuration.ConfigurationSection;

@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class MatchRules {
    final int duration;
    final int ringPeriod;
    final int ringWarning;
    final int minimumFloor;
    final int firstRing;
    final int celebrationTicks;

    static MatchRules read(Arena arena, ConfigurationSection settings, int defaultCelebration) {
        int celebration = readInt(settings, "celebration-seconds", defaultCelebration);

        return new MatchRules(
                Math.max(1, readInt(settings, "seconds", 180)),
                arena.ringPeriodSeconds == null ? Math.max(1, readInt(settings, "ring-period", 15)) : arena.ringPeriodSeconds,
                arena.ringWarningSeconds == null ? Math.max(0, readInt(settings, "warning", 5)) : arena.ringWarningSeconds,
                Math.max(1, readInt(settings, "minimum-floor", 3)),
                arena.firstRingSeconds == null ? Math.max(1, readInt(settings, "first-ring", 60)) : arena.firstRingSeconds,
                Math.max(0, Math.min(60, celebration)) * 20);
    }

    private static int readInt(ConfigurationSection settings, String key, int fallback) {
        return settings == null ? fallback : settings.getInt(key, fallback);
    }
}
