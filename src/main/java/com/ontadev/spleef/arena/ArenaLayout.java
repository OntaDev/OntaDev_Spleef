package com.ontadev.spleef.arena;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ArenaLayout {
    public final String id;
    public final String mode;
    public final int players;
    public final Map<String, List<String>> sides;
    private final List<String> slots;

    ArenaLayout(String id, String mode, int players, Map<String, List<String>> sides) {
        this.id = id;
        this.mode = mode;
        this.players = players;

        Map<String, List<String>> orderedSides = new LinkedHashMap<>();
        List<String> orderedSlots = new ArrayList<>();
        Set<String> names = new HashSet<>();
        List<Integer> sizes = new ArrayList<>();
        sides.forEach((side, members) -> {
            if (members.isEmpty()) {
                throw new IllegalArgumentException("Пустая сторона " + side + " в " + id);
            }
            orderedSides.put(side, List.copyOf(members));
            sizes.add(members.size());
            for (String slot : members) {
                if (!names.add(slot)) {
                    throw new IllegalArgumentException("Повтор точки " + slot + " в " + id);
                }
                orderedSlots.add(slot);
            }
        });

        if (names.size() != players || !validSizes(mode, players, sizes)) {
            throw new IllegalArgumentException("Некорректный состав раскладки " + id);
        }

        this.sides = Collections.unmodifiableMap(orderedSides);
        slots = List.copyOf(orderedSlots);
    }

    private static boolean validSizes(String mode, int players, List<Integer> sizes) {
        switch (mode) {
            case "duel":
                return sizes.equals(List.of(1, 1));
            case "ffa":
                return players >= 3 && sizes.stream().allMatch(size -> size == 1);
            case "teams":
                return sizes.size() >= 2 && sizes.get(0) >= 2 && sizes.stream().allMatch(sizes.get(0)::equals);
            case "one-vs-many":
                return sizes.size() == 2 && sizes.contains(1) && players >= 4;
            default:
                return false;
        }
    }

    public List<String> slots() {
        return slots;
    }
}
