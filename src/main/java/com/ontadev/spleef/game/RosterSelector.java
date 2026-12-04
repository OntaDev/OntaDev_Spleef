package com.ontadev.spleef.game;

import com.ontadev.spleef.arena.Arena;
import com.ontadev.spleef.arena.ArenaLayout;
import com.ontadev.spleef.game.Matchmaking.Entry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class RosterSelector {
    private final ToIntFunction<UUID> rating;

    List<Entry> roster(Entry first, List<Entry> waiting, Map<UUID, Entry> queue, Arena arena,
                       ArenaLayout layout, long now) {
        List<Entry> compatible = new ArrayList<>();
        for (Entry entry : waiting) {
            if (queue.get(entry.player) == entry && entry.mode.equals(first.mode)
                    && (entry.arena == null || entry.arena.equals(arena.id)) && withinRating(first, entry, now)) {
                compatible.add(entry);
            }
        }

        List<List<Entry>> groups = new ArrayList<>();
        Map<UUID, List<Entry>> parties = new HashMap<>();
        for (Entry entry : compatible) {
            if (entry.group == null) {
                groups.add(List.of(entry));
            } else {
                List<Entry> group = parties.get(entry.group);
                if (group == null) {
                    group = new ArrayList<>();
                    parties.put(entry.group, group);
                    groups.add(group);
                }
                group.add(entry);
            }
        }

        groups.removeIf(group -> group.size() != group.get(0).size);
        List<Entry> oldest = groups.stream().filter(group -> group.contains(first)).findFirst().orElse(null);
        if (oldest == null) {
            return List.of();
        }

        List<Integer> sizes = new ArrayList<>();
        layout.sides.values().forEach(side -> sizes.add(side.size()));
        List<Entry> result = new ArrayList<>();

        for (int firstSide = 0; firstSide < sizes.size(); firstSide++) {
            if (oldest.size() > sizes.get(firstSide)) {
                continue;
            }

            List<List<Entry>> sides = new ArrayList<>();
            for (int size : sizes) {
                sides.add(new ArrayList<>(size));
            }
            sides.get(firstSide).addAll(oldest);
            Set<List<Entry>> used = new HashSet<>();
            used.add(oldest);

            for (int side = 0; side < sizes.size(); side++) {
                List<Entry> members = sides.get(side);
                if (!members.isEmpty()) {
                    continue;
                }
                for (List<Entry> group : groups) {
                    if (group.size() > 1 && group.size() == sizes.get(side) && used.add(group)) {
                        members.addAll(group);
                        break;
                    }
                }
            }

            Iterator<List<Entry>> singles = groups.stream().filter(group -> group.size() == 1 && !used.contains(group)).iterator();
            result.clear();
            for (int side = 0; side < sizes.size(); side++) {
                List<Entry> members = sides.get(side);
                while (members.size() < sizes.get(side) && singles.hasNext()) {
                    members.addAll(singles.next());
                }
                if (members.size() != sizes.get(side)) {
                    break;
                }
                result.addAll(members);
            }

            if (result.size() == layout.players) {
                return result;
            }
        }

        return List.of();
    }

    private boolean withinRating(Entry first, Entry second, long now) {
        if (!first.mode.equals("ranked")) {
            return true;
        }

        long waited = (now - first.since) / 10_000;
        return Math.abs(rating.applyAsInt(first.player) - rating.applyAsInt(second.player)) <= Math.min(400, 100 + 50 * waited);
    }

}
