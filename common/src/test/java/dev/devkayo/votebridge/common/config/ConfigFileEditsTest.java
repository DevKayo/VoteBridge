package dev.devkayo.votebridge.common.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConfigFileEditsTest {

    private static final String SOURCE = String.join("\n",
            "# top comment",
            "vote-links:",
            "  - \"https://minecraftvote.net/vote/your-server\"",
            "",
            "broadcasts:",
            "  enabled: true # keep",
            "  cooldown-seconds: 300",
            "",
            "rewards:",
            "  default:",
            "    commands: [\"give {player} diamond 1\"]",
            "    message: \"hi\"",
            "  sites:",
            "    \"x\":",
            "      commands: [\"give {player} diamond 2\"]",
            "");

    @Test
    void setsABooleanAndKeepsTheRestOfTheFile() {
        String edited = ConfigFile.setBoolean(SOURCE, "broadcasts", "enabled", false, "");

        assertTrue(edited.contains("  enabled: false"));
        assertTrue(edited.contains("cooldown-seconds: 300"));
        assertTrue(edited.startsWith("# top comment"));
    }

    @Test
    void addsAndRemovesAVoteLink() {
        String added = ConfigFile.addListEntry(SOURCE, "vote-links", "https://example.org/vote");

        assertTrue(added.contains("  - \"https://example.org/vote\""));
        assertTrue(added.indexOf("example.org") > added.indexOf("your-server"));
        String removed = ConfigFile.removeListEntry(added, "vote-links", "https://example.org/vote");
        assertEquals(SOURCE, removed);
    }

    @Test
    void replacesOnlyTheDefaultRewardCommands() {
        String edited = ConfigFile.setDefaultRewardCommands(SOURCE,
                List.of("give {player} emerald 3", "tell {player} thanks"));

        assertTrue(edited.contains("    commands: ['give {player} emerald 3', 'tell {player} thanks']"));
        assertTrue(edited.contains("      commands: [\"give {player} diamond 2\"]"));
        assertFalse(edited.contains("diamond 1"));
    }

    @Test
    void aMissingBlockIsAddedAndAnUnknownLayoutIsReported() {
        String edited = ConfigFile.setBoolean("debug: false", "broadcasts", "enabled", false,
                "\nbroadcasts:\n  enabled: false\n");
        assertFalse(parse(edited).broadcasts().enabled());

        assertThrows(IllegalArgumentException.class, () -> ConfigFile.setBoolean(
                "broadcasts: { enabled: true }\n", "broadcasts", "enabled", false, "\nbroadcasts:\n  enabled: false\n"));
        assertThrows(IllegalArgumentException.class, () -> ConfigFile.setDefaultRewardCommands(
                "rewards:\n    default:\n        commands: [a]\n", List.of("b")));
    }

    @Test
    void aCommandWithQuotesSurvivesTheEdit() {
        String tellraw = "tellraw {player} {\"text\":\"it's \\\\ you\"}";
        String edited = ConfigFile.setDefaultRewardCommands(SOURCE, List.of(tellraw));
        assertEquals(List.of(tellraw), parse(edited).defaultReward().commands());

        String more = ConfigFile.editDefaultRewardCommands(edited, commands -> {
            commands.add("say hi");
            return commands;
        });
        assertEquals(List.of(tellraw, "say hi"), parse(more).defaultReward().commands());
    }

    private static PluginConfig parse(String yaml) {
        return ConfigLoader.parse(Yaml.read(new java.io.StringReader(yaml)));
    }

    @Test
    void refusesValuesThatCouldBreakTheYaml() {
        assertThrows(IllegalArgumentException.class,
                () -> ConfigFile.setDefaultRewardCommands(SOURCE, List.of("say a\nb")));
        assertThrows(IllegalArgumentException.class,
                () -> ConfigFile.addListEntry(SOURCE, "vote-links", "a\nb"));
    }
}
