package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.config.ConfigException;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.ExecuteMode;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.SiteSettings;
import dev.devkayo.votebridge.common.config.VotifierMode;
import dev.devkayo.votebridge.common.config.VotifierSettings;
import dev.devkayo.votebridge.common.config.Yaml;
import org.junit.jupiter.api.Test;

class ConfigLoaderTest {

    private static final String FULL = """
            site:
              enabled: true
              url: "https://minecraftvote.net/"
              key: "mv_secret"
              poll-seconds: 300
            vote-links:
              - "https://minecraftvote.net/vote/your-server"
            execute: PROXY
            proxy:
              secret: "shared"
            messages:
              prefix: "&a[Vote] &f"
              thanks: "&aThanks, {player}!"
            rewards:
              default:
                commands: ["give {player} diamond 1"]
                message: "&adefault"
                sound: "ENTITY_PLAYER_LEVELUP"
              sites:
                "MinecraftVote.net":
                  commands: ["give {player} diamond 2"]
            milestones:
              enabled: true
              period: TOTAL
              steps:
                5: { commands: ["give {player} gold_ingot 5"], message: "&6five" }
                25: { commands: ["give {player} diamond_block 1"] }
            vote-party:
              enabled: true
              votes-needed: 50
              commands: ["say Vote party!"]
              broadcast: "&6{needed} to go"
            offline:
              queue: true
              max-per-player: 50
            votifier:
              mode: SELF
              host: "127.0.0.1"
              port: 9000
              token: "secret-token"
            """;

    private static final String OFF_PLAIN = """
            votifier:
              mode: OFF
            """;

    private static final String OFF_QUOTED = """
            votifier:
              mode: "OFF"
            """;

    private static final String OFF_LOWER = """
            votifier:
              mode: off
            """;

    private static PluginConfig parse(String yaml) {
        return ConfigLoader.parse(Yaml.read(new StringReader(yaml)));
    }

    @Test
    void readsEveryPublicKey() {
        PluginConfig config = parse(FULL);

        assertTrue(config.site().enabled());
        assertEquals("https://minecraftvote.net", config.site().url());
        assertEquals("minecraftvote.net", config.site().host());
        assertEquals(300, config.site().pollSeconds());
        assertEquals(List.of("https://minecraftvote.net/vote/your-server"), config.voteLinks());
        assertEquals(ExecuteMode.PROXY, config.execute());
        assertEquals("shared", config.proxySecret());
        assertEquals("&aThanks, {player}!", config.messages().raw("thanks"));
        assertEquals("ENTITY_PLAYER_LEVELUP", config.defaultReward().sound());
        assertEquals(MilestonePeriod.TOTAL, config.milestones().period());
        assertEquals(List.of(5, 25), List.copyOf(config.milestones().steps().keySet()));
        assertEquals(50, config.voteParty().votesNeeded());
        assertTrue(config.offline().queue());
        assertEquals(50, config.offline().maxPerPlayer());
        assertEquals(VotifierMode.SELF, config.votifier().mode());
        assertEquals("127.0.0.1", config.votifier().host());
        assertEquals(9000, config.votifier().port());
        assertEquals("secret-token", config.votifier().token());
    }

    @Test
    void fallsBackToAutoWithoutAVotifierBlock() {
        VotifierSettings votifier = parse("site:\n  enabled: false\n").votifier();

        assertEquals(VotifierMode.AUTO, votifier.mode());
        assertEquals("0.0.0.0", votifier.host());
        assertEquals(VotifierSettings.DEFAULT_PORT, votifier.port());
        assertFalse(votifier.tokenSet());
    }

    @Test
    void refusesAnUnknownVotifierMode() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse("votifier:\n  mode: MAYBE\n"));
        assertEquals("votifier.mode: \"MAYBE\" is not one of AUTO, SELF, NUVOTIFIER, OFF.", error.getMessage());
    }

    @Test
    void readsSiteRewardKeysCaseInsensitively() {
        PluginConfig config = parse(FULL);

        assertEquals(List.of("give {player} diamond 2"),
                config.rewardFor("minecraftvote.net").commands());
    }

    @Test
    void fallsBackToDefaultsForAnEmptyFile() {
        PluginConfig config = parse("{}");

        assertTrue(config.site().enabled());
        assertFalse(config.site().usable());
        assertEquals(ExecuteMode.SERVER, config.execute());
        assertTrue(config.voteLinks().isEmpty());
        assertTrue(config.defaultReward().isEmpty());
    }

    @Test
    void clampsPollingToTheRateLimit() {
        assertEquals(SiteSettings.MIN_POLL_SECONDS, parse("site:\n  poll-seconds: 5\n").site().pollSeconds());
    }

    @Test
    void refusesAnUnknownExecuteMode() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse("execute: PROXI\n"));
        assertEquals("execute: \"PROXI\" is not one of PROXY, SERVER.", error.getMessage());
    }

    @Test
    void refusesAnUnknownMilestonePeriod() {
        assertThrows(ConfigException.class, () -> parse("milestones:\n  period: WEEKLY\n"));
    }

    @Test
    void anUnquotedNoTurnsAMessageOff() {
        assertEquals("", parse("messages:\n  thanks: no\n").messages().render("thanks", Map.of()));
    }

    @Test
    void fallbackDisablesVoteIntake() {
        assertEquals(VotifierMode.OFF, PluginConfig.fallback().votifier().mode());
    }

    @Test
    void ignoresMilestoneStepsThatAreNotNumbers() {
        PluginConfig config = parse("""
                milestones:
                  enabled: true
                  steps:
                    five: { commands: ["nope"] }
                    5: { commands: ["yes"] }
                """);

        assertEquals(List.of(5), List.copyOf(config.milestones().steps().keySet()));
    }

    @Test
    void keepsTheApiKeyOutOfLogLines() {
        assertFalse(parse(FULL).site().toString().contains("mv_secret"));
        assertFalse(parse(FULL).votifier().toString().contains("secret-token"));
    }

    @Test
    void readsAnUnquotedOffAsOff() {
        assertEquals(VotifierMode.OFF, parse(OFF_PLAIN).votifier().mode());
        assertEquals(VotifierMode.OFF, parse(OFF_QUOTED).votifier().mode());
        assertEquals(VotifierMode.OFF, parse(OFF_LOWER).votifier().mode());
    }

}
