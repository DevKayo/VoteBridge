package dev.devkayo.votebridge.common.config;

import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

public record Milestones(boolean enabled, MilestonePeriod period, NavigableMap<Integer, Reward> steps) {

    public Milestones {
        steps = Collections.unmodifiableNavigableMap(new TreeMap<>(steps));
    }

    public static Milestones disabled() {
        return new Milestones(false, MilestonePeriod.MONTHLY, new TreeMap<>());
    }

    /** Steps crossed by growing from {@code before} to {@code after}. */
    public Map<Integer, Reward> crossed(int before, int after) {
        if (!enabled || after <= before) {
            return Map.of();
        }
        return steps.subMap(before + 1, true, after, true);
    }
}
