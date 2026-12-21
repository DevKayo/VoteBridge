package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import dev.devkayo.votebridge.common.config.ConfigFile;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Yaml;
import dev.devkayo.votebridge.common.reward.PlatformDispatcher;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.store.VoteStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Ways a vote, a reward or the whole config used to get lost. */
class VoteLossTest {

    private static final String SITE = "minecraftvote.net";

    @TempDir
    Path folder;

    private final FakePlatform platform = new FakePlatform();

    @Test
    void anUnreadableConfigKeepsTheQueue() {
        VoteStore store = store("2026-12-21T12:00:00Z");
        store.enqueue("Notch", SITE, 50);
        platform.online.add("Notch");
        VoteService service = service(store, PluginConfig.fallback());

        assertEquals(0, service.claim("Notch"));
        assertEquals(1, store.queueSize("Notch"));

        service.config(parse("rewards: { default: { commands: [\"give {player}\"] } }"));
        assertEquals(1, service.claim("Notch"));
        assertEquals(List.of("give Notch"), platform.commands);
    }

    @Test
    void votesDuringShutdownWaitInTheQueue() {
        VoteStore store = store("2026-12-21T12:00:00Z");
        platform.online.add("Notch");
        platform.syncFailure = new IllegalStateException("plugin disabled");
        VoteService service = service(store, parse("rewards: { default: { commands: [\"give {player}\"] } }"));

        service.holdRewards();
        service.acceptVotifier("Notch", SITE, Instant.parse("2026-12-21T11:59:59Z"));

        assertEquals(1, store.queueSize("Notch"));
    }

    @Test
    void aVoteBeforeMidnightIsNotTheOneAfter() {
        VoteStore store = store("2026-12-21T00:10:01Z");
        assertTrue(store.firstSiteDelivery("Notch", true, Instant.parse("2026-12-21T00:10:00Z")));
        assertTrue(store.firstSiteDelivery("Notch", false, Instant.parse("2026-12-20T23:50:00Z")));
        assertFalse(store.firstSiteDelivery("Notch", false, Instant.parse("2026-12-21T00:10:00Z")));
    }

    @Test
    void aRetryWithinTheTrustedCastTimeIsStillKnown() throws IOException {
        Instant cast = Instant.parse("2026-12-20T00:00:00Z");
        VoteStore store = store("2026-12-20T00:00:00Z");
        store.firstVotifierDelivery("Notch", "x.org", cast);
        store.flush();

        VoteStore later = store("2026-12-21T23:00:00Z");
        later.load();
        assertFalse(later.firstVotifierDelivery("Notch", "x.org", cast));
    }

    @Test
    void anEmptyVoteFileIsMovedAsideAndReported() throws IOException {
        Files.writeString(folder.resolve("votes.yml"), "");
        assertThrows(IOException.class, () -> store("2026-12-21T12:00:00Z").load());
        try (var files = Files.list(folder)) {
            assertTrue(files.anyMatch(file -> file.getFileName().toString().startsWith("votes.yml.broken-")));
        }
    }

    @Test
    void rewardCommandsReplaceABlockList() {
        String source = """
                rewards:
                  default:
                    commands:
                      - "old one"
                      # a note
                      - "old two"
                    message: "hi"
                  sites: {}
                """;
        for (String config : List.of(source, source.replace("\n", "\r\n"), source.replace("      -", "    -"))) {
            PluginConfig edited = parse(ConfigFile.setDefaultRewardCommands(config, List.of("a", "b")));
            assertEquals(List.of("a", "b"), edited.defaultReward().commands());
            assertEquals("hi", edited.defaultReward().message());
        }
    }

    @Test
    void aLinkCanBeAddedToAnEmptyInlineList() {
        String edited = ConfigFile.addListEntry("vote-links: [] # none yet\ndebug: true\n", "vote-links", "https://x.org/v");
        assertEquals(List.of("https://x.org/v"), parse(edited).voteLinks());
        assertTrue(parse(edited).debug());
    }

    @Test
    void anEditThatBreaksTheConfigIsRefused() throws IOException {
        Path file = folder.resolve("config.yml");
        String source = "vote-links: [\"https://a.org\"]\n";
        Files.writeString(file, source);
        assertThrows(IOException.class,
                () -> ConfigFile.rewrite(file, text -> ConfigFile.addListEntry(text, "vote-links", "https://b.org")));
        assertEquals(source, Files.readString(file));
    }

    @Test
    void votesDuringShutdownAreKeptEvenWithoutAnOfflineQueue() {
        VoteStore store = store("2026-12-21T12:00:00Z");
        platform.online.add("Notch");
        VoteService service = service(store, parse("offline: { queue: false }\nrewards: { default: { commands: [a] } }"));

        service.holdRewards();
        service.accept("Notch", "x.org", true, Instant.parse("2026-12-21T12:00:00Z"));

        assertEquals(1, store.queueSize("Notch"));
    }

    @Test
    void aVoteWhileTheConfigIsUnreadableWaitsForTheFixedOne() {
        VoteStore store = store("2026-12-21T12:00:00Z");
        platform.online.add("Notch");
        VoteService service = service(store, PluginConfig.fallback());

        service.accept("Notch", "x.org", true, Instant.parse("2026-12-21T12:00:00Z"));
        assertEquals(1, store.queueSize("Notch"));

        service.config(parse("rewards: { default: { commands: [\"give {player}\"] } }"));
        service.claim("Notch");
        assertEquals(List.of("give Notch"), platform.commands);
    }

    @Test
    void aTestVoteDoesNotSwallowTheRealOne() {
        VoteStore store = store("2026-12-21T12:00:00Z");
        platform.online.add("Notch");
        VoteService service = service(store, parse("rewards: { default: { commands: [\"give {player}\"] } }"));

        service.acceptTest("Notch", SITE);
        service.acceptVotifier("Notch", SITE, Instant.parse("2026-12-21T11:59:59Z"));
        service.acceptTest("Notch", SITE);

        assertEquals(3, platform.commands.size());
    }

    @Test
    void votesOnBothSidesOfTheResetAreTwoVotes() {
        VoteStore store = store("2026-12-21T00:00:30Z");
        assertTrue(store.firstSiteDelivery("Notch", true, Instant.parse("2026-12-20T23:59:20Z")));
        assertTrue(store.firstSiteDelivery("Notch", false, Instant.parse("2026-12-21T00:00:20Z")));
        assertTrue(store.firstSiteDelivery("Alex", false, Instant.parse("2026-12-20T23:59:20Z")));
        assertTrue(store.firstSiteDelivery("Alex", true, Instant.parse("2026-12-21T00:00:20Z")));
    }

    @Test
    void aDeliveryThatCrossesMidnightIsStillTheSameVote() {
        VoteStore store = store("2026-12-21T00:00:05Z");
        platform.online.add("Notch");
        VoteService service = service(store, parse("site: { key: abcdefghijklmnop }\nrewards: { default: { commands: [a] } }"));
        Instant now = Instant.parse("2026-12-21T00:00:05Z");
        Instant cast = Instant.parse("2026-12-20T23:59:50Z");

        service.acceptVotifier("Notch", SITE, VoteInput.sentCastAt(String.valueOf(cast.toEpochMilli()), now));
        service.accept("Notch", SITE, false, cast);

        assertEquals(1, platform.commands.size());
    }

    @Test
    void aSlowServerClockStillRecognisesTheSameVote() {
        VoteStore store = store("2026-12-21T12:00:00Z");
        Instant cast = Instant.parse("2026-12-21T12:05:00Z");
        assertTrue(store.firstSiteDelivery("Notch", true, cast));
        assertFalse(store.firstSiteDelivery("Notch", false, cast));
    }

    @Test
    void lastMonthsCountDoesNotReachTheNewMonth() {
        VoteStore proxy = store("2027-02-01T00:00:05Z");
        proxy.addVote("Notch", MilestonePeriod.MONTHLY);
        proxy.raiseCounts("Notch", 41, 41);
        assertEquals(1, proxy.votes("Notch").month());
        assertEquals(41, proxy.votes("Notch").total());

        VoteStore later = store("2027-02-01T00:10:00Z");
        later.raiseCounts("Notch", 41, 3);
        assertEquals(3, later.votes("Notch").month());
    }

    @Test
    void aSiteWithoutABroadcastDoesNotStartTheCooldown() {
        platform.online.add("Notch");
        VoteService service = service(store("2026-12-21T12:00:00Z"), parse("""
                rewards:
                  default: { commands: [a] }
                  sites: { "x.org": { commands: [b], broadcast: "{player} voted" } }
                broadcasts: { enabled: true, cooldown-seconds: 300 }
                """));
        Instant now = Instant.parse("2026-12-21T12:00:00Z");
        service.accept("Notch", "quiet.org", true, now);
        service.accept("Notch", "x.org", true, now);
        service.accept("Notch", "x.org", true, now);
        assertEquals(1, platform.broadcasts.size());
    }

    @Test
    void theFileOfThePreviousDaysIsKept() throws IOException {
        for (int day = 10; day < 20; day++) {
            VoteStore store = store("2026-12-" + day + "T12:00:00Z");
            store.load();
            store.addVote("Notch", MilestonePeriod.TOTAL);
            store.flush();
        }
        try (var files = Files.list(folder.resolve("backups"))) {
            assertEquals(List.of("votes.yml.2026-12-13", "votes.yml.2026-12-14", "votes.yml.2026-12-15",
                    "votes.yml.2026-12-16", "votes.yml.2026-12-17", "votes.yml.2026-12-18", "votes.yml.2026-12-19"),
                    files.map(file -> file.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void savingManyPlayersDoesNotHoldUpTheServer() throws Exception {
        VoteStore store = store("2026-12-21T12:00:00Z");
        for (int index = 0; index < 20_000; index++) {
            store.addVote("Player" + index, MilestonePeriod.TOTAL);
        }
        var saving = java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                store.flush();
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
        long started = System.nanoTime();
        long longest = 0;
        while (!saving.isDone()) {
            long before = System.nanoTime();
            store.votes("Player1");
            longest = Math.max(longest, System.nanoTime() - before);
        }
        saving.get();
        long whole = System.nanoTime() - started;
        assertTrue(longest * 2 < whole, "a read waited " + longest / 1_000_000 + " of " + whole / 1_000_000 + " ms");
    }

    private VoteStore store(String now) {
        return new VoteStore(folder.resolve("votes.yml"), Clock.fixed(Instant.parse(now), ZoneOffset.UTC));
    }

    private VoteService service(VoteStore store, PluginConfig config) {
        return new VoteService(platform, store, new RewardEngine(new PlatformDispatcher(platform)), config);
    }

    private static PluginConfig parse(String yaml) {
        return ConfigLoader.parse(Yaml.read(new StringReader(yaml)));
    }
}
