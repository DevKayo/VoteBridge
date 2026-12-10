package dev.devkayo.votebridge.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import dev.devkayo.votebridge.common.config.ConfigFile;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Yaml;
import org.junit.jupiter.api.Test;

/** What the admin window writes must leave the shipped config.yml loadable. */
class AdminEditsOnShippedConfigTest {

    private static String shipped() throws IOException {
        try (InputStream stream = AdminEditsOnShippedConfigTest.class.getClassLoader().getResourceAsStream("config.yml")) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static PluginConfig parse(String source) throws IOException {
        return ConfigLoader.parse(Yaml.read(new java.io.ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void rewardCommandsLinksKeyAndSwitchesAllSurviveARoundTrip() throws IOException {
        String edited = shipped();
        edited = ConfigFile.setDefaultRewardCommands(edited, List.of("give {player} diamond 3", "tell {player} hi"));
        edited = ConfigFile.addListEntry(edited, "vote-links", "https://example.org/vote/abc");
        edited = ConfigFile.setInBlock(edited, "site", "key", "mv_abcdefghijklmnop1234", "\nsite:\n  key: \"x\"\n");
        edited = ConfigFile.setBoolean(edited, "broadcasts", "enabled", false);
        edited = ConfigFile.setBoolean(edited, "reminder", "enabled", false);

        PluginConfig config = parse(edited);

        assertEquals(List.of("give {player} diamond 3", "tell {player} hi"), config.defaultReward().commands());
        assertTrue(config.voteLinks().contains("https://example.org/vote/abc"));
        assertEquals("mv_abcdefghijklmnop1234", config.site().key());
        assertFalse(config.broadcasts().enabled());
        assertFalse(config.reminder().enabled());
        assertEquals(List.of("give {player} diamond 2"), config.siteRewards().get("minecraftvote.net").commands());
        assertTrue(edited.contains("# Quick start (3 steps)"));
    }

    @Test
    void anEmptyRewardListIsStillValid() throws IOException {
        PluginConfig config = parse(ConfigFile.setDefaultRewardCommands(shipped(), List.of()));

        assertTrue(config.defaultReward().commands().isEmpty());
    }
}
