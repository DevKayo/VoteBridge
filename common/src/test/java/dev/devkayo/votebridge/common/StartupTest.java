package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.ExecuteMode;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Yaml;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import org.junit.jupiter.api.Test;

class StartupTest {

    @Test
    void summarisesIntakeRoleSiteAndSetup() {
        PluginConfig config = parse("""
                site:
                  enabled: true
                  key: "mv_key"
                vote-links:
                  - "https://minecraftvote.net/vote/x"
                rewards:
                  sites:
                    "a.net": { commands: ["a"] }
                    "b.net": { commands: ["b"] }
                milestones:
                  enabled: true
                """);

        List<String> lines = Startup.lines(
                "1.0.0", config, "the built in listener on 0.0.0.0:8192.", "Role: single server.");

        assertEquals(4, lines.size(), lines.toString());
        assertTrue(lines.get(0).contains("0.0.0.0:8192"), lines.get(0));
        assertEquals("Role: single server.", lines.get(1));
        assertTrue(lines.get(2).contains("every 300 seconds"), lines.get(2));
        assertTrue(lines.get(3).contains("2 vote sites"), lines.get(3));
        assertTrue(lines.get(3).contains("milestones on"), lines.get(3));
        assertTrue(lines.get(3).contains("vote party off"), lines.get(3));
    }

    @Test
    void saysWhyTheSiteApiIsOff() {
        assertTrue(lines("site:\n  enabled: true\n").get(2)
                .contains("site.key in config.yml is empty"));
        assertTrue(lines("site:\n  enabled: false\n").get(2)
                .contains("Set site.enabled to true"));
    }

    @Test
    void mentionsDebugOnlyWhenItIsOn() {
        assertTrue(lines("debug: true\n").get(3).contains("debug on"));
        assertFalse(lines("debug: false\n").get(3).contains("debug"));
    }

    @Test
    void roleLineDescribesForwarding() {
        String channel = ProxyVoteMessage.CHANNEL;

        assertTrue(Startup.serverRole(channel, "a-secret").contains("ready as a backend"));
        assertTrue(Startup.serverRole(channel, "a-secret").contains(channel));
        assertTrue(Startup.serverRole(channel, "").contains("NOT accepted"));

        assertTrue(Startup.proxyRole(ExecuteMode.SERVER, channel, "a-secret")
                .contains("forwarding it to the backend"));
        assertTrue(Startup.proxyRole(ExecuteMode.SERVER, channel, "a-secret").contains(channel));
        assertTrue(Startup.proxyRole(ExecuteMode.SERVER, channel, "")
                .contains("nothing is forwarded"));
        assertTrue(Startup.proxyRole(ExecuteMode.PROXY, channel, "a-secret")
                .contains("running the rewards itself"));
    }

    private static List<String> lines(String yaml) {
        return Startup.lines("1.0.0", parse(yaml), "x", "Role: single server.");
    }

    private static PluginConfig parse(String yaml) {
        return ConfigLoader.parse(Yaml.read(new StringReader(yaml)));
    }
}
