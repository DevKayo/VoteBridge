package dev.devkayo.votebridge.common.votifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReplayGuardTest {

    private static final long KEEP = 1_000L;

    @Test
    void refusesARepeatInsideTheWindow() {
        ReplayGuard guard = new ReplayGuard(KEEP, 10);
        assertTrue(guard.firstSeen(new byte[] {1, 2, 3}, 0L));
        assertFalse(guard.firstSeen(new byte[] {1, 2, 3}, KEEP - 1));
        assertTrue(guard.firstSeen(new byte[] {1, 2, 4}, KEEP - 1));
    }

    @Test
    void forgetsAfterTheWindow() {
        ReplayGuard guard = new ReplayGuard(KEEP, 10);
        guard.firstSeen(new byte[] {1}, 0L);
        assertTrue(guard.firstSeen(new byte[] {1}, KEEP));
    }

    @Test
    void staysWithinItsCapacity() {
        ReplayGuard guard = new ReplayGuard(KEEP, 3);
        for (byte value = 0; value < 10; value++) {
            guard.firstSeen(new byte[] {value}, 0L);
        }
        assertEquals(3, guard.size());
        assertFalse(guard.firstSeen(new byte[] {9}, 0L));
        assertTrue(guard.firstSeen(new byte[] {0}, 0L));
    }
}
