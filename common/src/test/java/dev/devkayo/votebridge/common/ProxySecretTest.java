package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Yaml;
import dev.devkayo.votebridge.common.proxy.ProxySecret;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProxySecretTest {

    private static final String CONFIG = """
            # a comment that has to survive
            site:
              enabled: false

            execute: SERVER

            # the proxy block, with its own comment
            proxy:
              secret: ""

            offline:
              queue: true
            """;

    @Test
    void generatesSecretsThatAreRandomAndYamlSafe() {
        String secret = ProxySecret.generate();

        assertTrue(secret.matches("[A-Za-z0-9]{40}"), secret);
        assertNotEquals(secret, ProxySecret.generate());
    }

    @Test
    void keepsASecretTheOwnerAlreadySet(@TempDir Path folder) throws Exception {
        Path file = write(folder);

        assertEquals("copied-from-the-proxy", ProxySecret.ensure(file, "copied-from-the-proxy"));
        assertEquals(CONFIG, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void writesGeneratedSecretAndKeepsComments(@TempDir Path folder) throws Exception {
        Path file = write(folder);

        String secret = ProxySecret.ensure(file, "");

        String written = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(written.contains("# a comment that has to survive"), written);
        assertTrue(written.contains("# the proxy block, with its own comment"), written);
        assertTrue(written.contains("  secret: \"" + secret + "\""), written);
        assertEquals(secret, parse(written).proxySecret());
        assertTrue(parse(written).offline().queue(), "the rest of the file still parses");
    }

    @Test
    void appendsABlockToAnOlderConfig(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, "site:\n  enabled: false\n");

        String secret = ProxySecret.ensure(file, "");

        String written = Files.readString(file, StandardCharsets.UTF_8);
        assertEquals(secret, parse(written).proxySecret());
        assertTrue(written.startsWith("site:"), written);
    }

    @Test
    void fillGeneratesOnlyOnce(@TempDir Path folder) throws Exception {
        Path file = write(folder);
        FakePlatform platform = new FakePlatform();

        PluginConfig filled = ProxySecret.fill(platform, file, parse(CONFIG));
        String afterFirst = Files.readString(file, StandardCharsets.UTF_8);
        PluginConfig again = ProxySecret.fill(platform, file, filled);

        assertTrue(ProxySecret.usable(filled.proxySecret()));
        assertEquals(filled.proxySecret(), again.proxySecret());
        assertEquals(afterFirst, Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(1, platform.notes.size(), platform.notes.toString());
        assertTrue(platform.notes.get(0).contains("new one was generated"), platform.notes.toString());
        assertFalse(platform.notes.get(0).contains(filled.proxySecret()), "secret must not be logged");
    }

    @Test
    void fillWarnsWhenTheFileIsMissing(@TempDir Path folder) {
        Path missing = folder.resolve("gone").resolve("config.yml");
        FakePlatform platform = new FakePlatform();

        PluginConfig filled = ProxySecret.fill(platform, missing, parse(CONFIG));

        assertFalse(ProxySecret.usable(filled.proxySecret()));
        assertTrue(platform.notes.stream().anyMatch(note -> note.contains(missing.toString())),
                platform.notes.toString());
    }

    @Test
    void forwardingWarningNamesTheFile(@TempDir Path folder) {
        Path file = folder.resolve("config.yml");

        assertNull(ProxySecret.forwardingWarning("a-shared-secret", file));

        String warning = ProxySecret.forwardingWarning("", file);
        assertNotNull(warning);
        assertTrue(warning.contains(file.toString()), warning);
        assertTrue(warning.contains("execute is SERVER"), warning);
        assertTrue(warning.contains("no vote is lost"), warning);
    }

    @Test
    void mismatchWarningNamesFileAndCommand(@TempDir Path folder) {
        String warning = ProxySecret.mismatchWarning(folder.resolve("config.yml"));

        assertTrue(warning.contains(folder.resolve("config.yml").toString()), warning);
        assertTrue(warning.contains("/vb proxysecret"), warning);
    }

    private static Path write(Path folder) throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, CONFIG);
        return file;
    }

    private static PluginConfig parse(String yaml) {
        return ConfigLoader.parse(Yaml.read(new StringReader(yaml)));
    }
}
