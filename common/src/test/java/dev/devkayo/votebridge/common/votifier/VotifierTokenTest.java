package dev.devkayo.votebridge.common.votifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.VotifierMode;
import dev.devkayo.votebridge.common.config.Yaml;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VotifierTokenTest {

    private static final String CONFIG = """
            # a comment that has to survive
            site:
              enabled: false

            votifier:
              mode: AUTO
              port: 8192
              token: ""

            execute: SERVER
            """;

    @Test
    void keepsATokenThatIsAlreadySet(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, CONFIG);
        assertEquals("mine", VotifierToken.ensure(file, "mine"));
        assertEquals(CONFIG, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void writesAGeneratedTokenIntoTheBlock(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, CONFIG);
        String token = VotifierToken.ensure(file, "");

        String written = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(written.contains("# a comment that has to survive"), written);
        assertTrue(written.contains("  token: \"" + token + "\""), written);
        assertEquals(token, read(written).votifier().token());
        assertEquals(VotifierMode.AUTO, read(written).votifier().mode());
    }

    @Test
    void appendsABlockToAnOlderConfig() {
        String written = VotifierToken.insert("site:\n  enabled: false\n", "abc");
        PluginConfig config = read(written);
        assertEquals("abc", config.votifier().token());
        assertEquals(8192, config.votifier().port());
    }

    @Test
    void addsTheLineWhenTheBlockHasNoTokenYet() {
        String written = VotifierToken.insert("votifier:\n  mode: SELF\nexecute: PROXY\n", "abc");
        PluginConfig config = read(written);
        assertEquals("abc", config.votifier().token());
        assertEquals(VotifierMode.SELF, config.votifier().mode());
    }

    @Test
    void generatesTokensThatAreRandomAndYamlSafe() {
        String token = VotifierToken.generate();
        assertEquals(32, token.length());
        assertTrue(token.matches("[A-Za-z0-9]+"), token);
        assertTrue(!token.equals(VotifierToken.generate()));
    }

    private static PluginConfig read(String yaml) {
        return ConfigLoader.parse(Yaml.read(new java.io.StringReader(yaml)));
    }
}
