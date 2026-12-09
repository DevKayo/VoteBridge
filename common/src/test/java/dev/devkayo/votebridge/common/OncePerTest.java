package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OncePerTest {

    private static final long MINUTE = 60_000L;

    @Test
    void firesOnceAndThenOnlyAfterTheInterval() {
        OncePer limit = new OncePer(10 * MINUTE);

        assertTrue(limit.due(0L));
        assertFalse(limit.due(MINUTE));
        assertFalse(limit.due(9 * MINUTE));
        assertTrue(limit.due(10 * MINUTE));
        assertFalse(limit.due(11 * MINUTE));
    }

    @Test
    void firstCallFiresForAnyClockValue() {
        assertTrue(new OncePer(MINUTE).due(Long.MIN_VALUE + 1));
    }
}
