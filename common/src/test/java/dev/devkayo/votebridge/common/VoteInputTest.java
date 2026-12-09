package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class VoteInputTest {

    @Test
    void acceptsJavaAndFloodgateNames() {
        for (String name : List.of("Notch", "a", "Steve_123", "ABCDEFGHIJKLMNOP", ".Steve", "*Steve")) {
            assertTrue(VoteInput.validPlayer(name), name);
        }
    }

    @Test
    void refusesWhatWouldChangeACommand() {
        for (String name : List.of("@a", "@p", "Steve run op Me", "Steve;op Me", "Steve\nop Me",
                "", "ABCDEFGHIJKLMNOPQ", "\ud800", "St&eve", "..Steve", "Ste ve")) {
            assertFalse(VoteInput.validPlayer(name), name);
        }
        assertFalse(VoteInput.validPlayer(null));
    }

    @Test
    void cleansSiteNamesInsteadOfDroppingTheVote() {
        assertEquals("MinecraftVote.net", VoteInput.site("MinecraftVote.net"));
        assertEquals("Minecraft Server List", VoteInput.site("Minecraft Server List"));
        assertEquals("Evilkl Site", VoteInput.site("Evil&k&l Site"));
        assertEquals("unknown", VoteInput.site("§§"));
        assertEquals("unknown", VoteInput.site(null));
        assertEquals("unknown", VoteInput.site("\ud800"));
        assertEquals(64, VoteInput.site("x".repeat(200)).length());
    }

    @Test
    void readsTheCastTimeInEveryCommonFormat() {
        Instant now = Instant.parse("2026-12-09T12:00:00Z");
        Instant cast = Instant.parse("2026-12-09T11:40:00.123Z");
        assertEquals(cast, VoteInput.castAt(Long.toString(cast.toEpochMilli()), now));
        assertEquals(cast.minusMillis(123), VoteInput.castAt(Long.toString(cast.getEpochSecond()), now));
        assertEquals(cast, VoteInput.castAt("2026-12-09T11:40:00.123Z", now));
    }

    @Test
    void fallsBackToNowForMissingOrImplausibleTimes() {
        Instant now = Instant.parse("2026-12-09T12:00:00Z");
        assertEquals(now, VoteInput.castAt(null, now));
        assertEquals(now, VoteInput.castAt("yesterday", now));
        assertEquals(now, VoteInput.castAt("0", now));
        assertEquals(now, VoteInput.castAt("2030-01-01T00:00:00Z", now));
    }
}
