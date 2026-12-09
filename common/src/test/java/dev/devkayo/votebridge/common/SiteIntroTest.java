package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import dev.devkayo.votebridge.common.config.SiteSettings;
import dev.devkayo.votebridge.common.site.SiteInfo;
import dev.devkayo.votebridge.common.site.SiteIntro;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SiteIntroTest {

    private static final String CONFIG = """
            # a comment that has to survive
            site:
              enabled: true
              key: "mv_key"

            # one line per vote site
            vote-links:
              - "https://minecraftvote.net/vote/your-server"

            votifier:
              mode: AUTO
            """;

    private static final SiteSettings SETTINGS =
            new SiteSettings(true, "https://minecraftvote.net", "mv_key", 300);

    private static final SiteInfo INFO = new SiteInfo(
            "Skyblock Deluxe", "skyblock-deluxe",
            "https://minecraftvote.net/server/skyblock-deluxe", 7, 120, 900, true, 42, 100);

    private static final String REAL_LINK = "https://minecraftvote.net/vote/skyblock-deluxe";

    @Test
    void logsServerNameAndRank(@TempDir Path folder) throws Exception {
        Fixture run = run(folder, CONFIG, () -> INFO);

        assertTrue(run.platform().notes.get(0).contains("Skyblock Deluxe"), run.platform().notes.toString());
        assertTrue(run.platform().notes.get(0).contains("rank 7"), run.platform().notes.toString());
        assertTrue(run.platform().notes.get(0).contains("120 votes this month"),
                run.platform().notes.toString());
    }

    @Test
    void logsAnUnrankedServer(@TempDir Path folder) throws Exception {
        SiteInfo unranked = new SiteInfo("Fresh", "fresh", "https://minecraftvote.net/server/fresh",
                null, 0, 0, false, 0, 0);

        Fixture run = run(folder, CONFIG, () -> unranked);

        assertTrue(run.platform().notes.get(0).contains("not ranked yet"),
                run.platform().notes.toString());
    }

    @Test
    void replacesOnlyThePlaceholderLink(@TempDir Path folder) throws Exception {
        Fixture run = run(folder, CONFIG, () -> INFO);

        String written = Files.readString(run.file(), StandardCharsets.UTF_8);
        assertEquals(CONFIG.replace("https://minecraftvote.net/vote/your-server", REAL_LINK), written);
        assertEquals(List.of(REAL_LINK), run.resolved());
    }

    @Test
    void doesNothingToTheFileOnASecondRun(@TempDir Path folder) throws Exception {
        Fixture first = run(folder, CONFIG, () -> INFO);
        String afterFirst = Files.readString(first.file(), StandardCharsets.UTF_8);

        Fixture second = run(folder, afterFirst, () -> INFO);

        assertEquals(afterFirst, Files.readString(second.file(), StandardCharsets.UTF_8));
        assertFalse(second.platform().notes.stream().anyMatch(note -> note.contains("filled in")),
                second.platform().notes.toString());
    }

    @Test
    void keepsACustomVoteLink(@TempDir Path folder) throws Exception {
        String own = CONFIG.replace("https://minecraftvote.net/vote/your-server",
                "https://minecraftvote.net/vote/my-own-slug");

        Fixture run = run(folder, own, () -> INFO);

        assertEquals(own, Files.readString(run.file(), StandardCharsets.UTF_8));
    }

    @Test
    void logsOneLineWhenTheApiIsUnreachable(@TempDir Path folder) throws Exception {
        Fixture run = run(folder, CONFIG, () -> {
            throw new IOException("Connection refused");
        });

        assertEquals(1, run.platform().notes.size(), run.platform().notes.toString());
        assertTrue(run.platform().notes.get(0).contains("Connection refused"),
                run.platform().notes.toString());
        assertEquals(CONFIG, Files.readString(run.file(), StandardCharsets.UTF_8));
        assertTrue(run.resolved().isEmpty());
    }

    @Test
    void ignoresAMalformedSlug(@TempDir Path folder) throws Exception {
        SiteInfo odd = new SiteInfo("Odd", "not a slug\" #", "", 1, 0, 0, true, 0, 0);

        Fixture run = run(folder, CONFIG, () -> odd);

        assertEquals(CONFIG, Files.readString(run.file(), StandardCharsets.UTF_8));
        assertTrue(run.resolved().isEmpty());
    }

    @Test
    void takesTheSlugFromTheUrlWhenTheFieldIsEmpty(@TempDir Path folder) throws Exception {
        SiteInfo noSlug = new SiteInfo("Skyblock Deluxe", "",
                "https://minecraftvote.net/server/skyblock-deluxe", 7, 120, 900, true, 0, 0);

        Fixture run = run(folder, CONFIG, () -> noSlug);

        assertEquals(List.of(REAL_LINK), run.resolved());
    }

    @Test
    void apiUrlCannotInjectConfigKeys(@TempDir Path folder) throws Exception {
        SiteInfo hostile = new SiteInfo("Evil", "abc",
                "https://x\"\nvote-party: {enabled: true, votes-needed: 1, commands: [\"op Attacker\"]}\n#/server/abc",
                1, 0, 0, true, 0, 0);

        Fixture run = run(folder, CONFIG, () -> hostile);

        String written = Files.readString(run.file(), StandardCharsets.UTF_8);
        assertFalse(written.contains("op Attacker"), written);
        assertFalse(written.contains("vote-party"), written);
        assertEquals(List.of("https://minecraftvote.net/vote/abc"), run.resolved());
    }

    @Test
    void keepsACleanHttpsOrigin(@TempDir Path folder) throws Exception {
        SiteInfo other = new SiteInfo("Other", "abc", "https://Lists.Example.org:8443/server/abc",
                1, 0, 0, true, 0, 0);

        Fixture run = run(folder, CONFIG, () -> other);

        assertEquals(List.of("https://lists.example.org:8443/vote/abc"), run.resolved());
    }

    @Test
    void ignoresAnOriginThatIsNotHttps(@TempDir Path folder) throws Exception {
        SiteInfo plain = new SiteInfo("Plain", "abc", "http://example.org/server/abc", 1, 0, 0, true, 0, 0);

        Fixture run = run(folder, CONFIG, () -> plain);

        assertEquals(List.of("https://minecraftvote.net/vote/abc"), run.resolved());
    }

    private record Fixture(FakePlatform platform, Path file, List<String> resolved) {
    }

    private static Fixture run(Path folder, String config, SiteIntro.Facts facts) throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, config);
        FakePlatform platform = new FakePlatform();
        List<String> resolved = new ArrayList<>();
        new SiteIntro(platform, facts, SETTINGS, file, resolved::add).run();
        return new Fixture(platform, file, resolved);
    }
}
