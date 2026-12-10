package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.Map;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.Messages;
import dev.devkayo.votebridge.common.config.Yaml;
import org.junit.jupiter.api.Test;

class MessagesTest {

    private static Messages parse(String yaml) {
        return ConfigLoader.parse(Yaml.read(new StringReader(yaml))).messages();
    }

    @Test
    void anEmptyMessageSendsNothing() {
        Messages messages = parse("""
                messages:
                  prefix: "&a[Vote] &f"
                  thanks: ""
                """);

        assertEquals("", messages.render("thanks", Map.of("player", "Notch")));
    }

    @Test
    void prefixGoesWhereItIsWritten() {
        Messages messages = parse("""
                messages:
                  prefix: "[V] "
                  thanks: "{prefix}hello {player}"
                  links-entry: "- {link}"
                  claimed: "done, {prefix}{count}"
                """);

        assertEquals("[V] hello Notch", messages.render("thanks", Map.of("player", "Notch")));
        assertEquals("- https://x", messages.render("links-entry", Map.of("link", "https://x")));
        assertEquals("done, [V] 3", messages.render("claimed", Map.of("count", "3")));
    }

    @Test
    void leavesUnknownPlaceholders() {
        Messages messages = parse("""
                messages:
                  prefix: ""
                  thanks: "hi {player}, you owe {nonsense}"
                """);

        assertEquals("hi Notch, you owe {nonsense}", messages.render("thanks", Map.of("player", "Notch")));
    }

    @Test
    void missingKeyFallsBackToDefault() {
        Messages messages = parse("messages:\n  prefix: \"[V] \"\n");

        assertEquals("[V] " + Text.color("&#FF0072You may not do that."),
                messages.render("no-permission", Map.of()));
        assertTrue(messages.raw("usage").contains("proxysecret"), messages.raw("usage"));
    }

    @Test
    void translatesColourCodes() {
        Messages messages = parse("""
                messages:
                  prefix: "&a"
                  reloaded: "{prefix}&fdone"
                """);

        assertEquals(Text.color("&a&fdone"), messages.render("reloaded", Map.of()));
    }
}
