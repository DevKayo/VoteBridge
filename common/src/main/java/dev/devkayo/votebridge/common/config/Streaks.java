package dev.devkayo.votebridge.common.config;

import java.util.Collections;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Rewards for voting on several days in a row, counted in UTC days. */
public record Streaks(boolean enabled, NavigableMap<Integer, Reward> steps) {

    public Streaks {
        steps = Collections.unmodifiableNavigableMap(new TreeMap<>(steps));
    }

    public static Streaks disabled() {
        return new Streaks(false, new TreeMap<>());
    }

    /** The step reached by a vote that made the streak {@code streak} days long, if any. */
    public Reward reached(int streak) {
        return enabled ? steps.get(streak) : null;
    }
}
