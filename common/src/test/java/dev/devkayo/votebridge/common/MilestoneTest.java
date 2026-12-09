package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.TreeMap;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.Milestones;
import dev.devkayo.votebridge.common.config.Reward;
import org.junit.jupiter.api.Test;

class MilestoneTest {

    private static Milestones steps(boolean enabled) {
        TreeMap<Integer, Reward> steps = new TreeMap<>();
        steps.put(5, new Reward(List.of("five"), "", "", ""));
        steps.put(25, new Reward(List.of("twentyfive"), "", "", ""));
        return new Milestones(enabled, MilestonePeriod.MONTHLY, steps);
    }

    @Test
    void triggersWhenTheStepIsReached() {
        assertEquals(List.of(5), List.copyOf(steps(true).crossed(4, 5).keySet()));
    }

    @Test
    void doesNotTriggerBeforeTheStep() {
        assertTrue(steps(true).crossed(3, 4).isEmpty());
    }

    @Test
    void doesNotTriggerTheSameStepTwice() {
        assertTrue(steps(true).crossed(5, 6).isEmpty());
    }

    @Test
    void triggersEveryStepSkippedByABatch() {
        assertEquals(List.of(5, 25), List.copyOf(steps(true).crossed(0, 30).keySet()));
    }

    @Test
    void staysSilentWhenDisabled() {
        assertTrue(steps(false).crossed(4, 5).isEmpty());
    }

    @Test
    void ignoresCountsThatDidNotGrow() {
        assertTrue(steps(true).crossed(10, 10).isEmpty());
    }
}
