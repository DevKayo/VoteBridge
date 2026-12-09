package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
}
