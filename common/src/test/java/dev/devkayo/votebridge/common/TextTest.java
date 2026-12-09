package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;

class TextTest {

    @Test
    void replacesEveryKnownPlaceholder() {
        String template = "{player} {site} {votes} {votes_month} {count} {needed}";
        Map<String, String> values = Map.of(
                "player", "Notch",
                "site", "minecraftvote.net",
                "votes", "12",
                "votes_month", "3",
                "count", "2",
                "needed", "7");

        assertEquals("Notch minecraftvote.net 12 3 2 7", Text.fill(template, values));
    }

    @Test
    void leavesUnknownPlaceholdersAlone() {
        assertEquals("{nope}", Text.fill("{nope}", Map.of("player", "Notch")));
    }

    @Test
    void translatesColourCodes() {
        assertEquals("§aHello §fNotch", Text.color("&aHello &fNotch"));
    }

    @Test
    void translatesHexColours() {
        assertEquals("§x§5§b§c§2§3§6Vote §7now", Text.color("&#5BC236Vote &7now"));
    }

    @Test
    void leavesBrokenHexAlone() {
        assertEquals("&#5BC2 &#zzzzzz", Text.color("&#5BC2 &#zzzzzz"));
    }

    @Test
    void stripsHexColours() {
        assertEquals("VOTE ▷ ok", Text.strip("&#5BC236&lVOTE &8▷ &7ok"));
    }

    @Test
    void keepsUnknownAmpersandSequences() {
        assertEquals("Tom & Jerry", Text.color("Tom & Jerry"));
    }

    @Test
    void fillsBeforeColouring() {
        assertEquals("§aNotch", Text.render("&a{player}", Map.of("player", "Notch")));
    }

    @Test
    void treatsNullAsEmpty() {
        assertEquals("", Text.color(null));
        assertEquals("", Text.fill(null, Map.of()));
    }
}
