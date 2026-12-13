package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.store.LastVotes;
import dev.devkayo.votebridge.common.store.NetworkCount;
import dev.devkayo.votebridge.common.store.NetworkSync;
import dev.devkayo.votebridge.common.store.QueuedVote;
import dev.devkayo.votebridge.common.store.TopVoter;
import dev.devkayo.votebridge.common.store.VoteCounts;
import dev.devkayo.votebridge.common.store.VoteStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VoteStoreTest {

    private static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void set(Instant instant) {
            now = instant;
        }
    }

    @Test
    void countsTotalAndMonthSeparately(@TempDir Path folder) {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());

        store.addVote("Notch", MilestonePeriod.MONTHLY);
        VoteCounts second = store.addVote("Notch", MilestonePeriod.MONTHLY);

        assertEquals(2, second.total());
        assertEquals(2, second.month());
        assertEquals(1, second.before());
        assertEquals(2, second.after());
    }

    @Test
    void reportsTheTotalWhenTheMilestonePeriodIsTotal(@TempDir Path folder) {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());

        VoteCounts counts = store.addVote("Notch", MilestonePeriod.TOTAL);

        assertEquals(0, counts.before());
        assertEquals(1, counts.after());
    }

    @Test
    void resetsTheMonthlyCountWhenTheMonthTurns(@TempDir Path folder) {
        MovableClock clock = new MovableClock(Instant.parse("2026-01-31T23:00:00Z"));
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);

        store.addVote("Notch", MilestonePeriod.MONTHLY);
        store.addVote("Notch", MilestonePeriod.MONTHLY);
        clock.set(Instant.parse("2026-02-01T00:30:00Z"));
        VoteCounts afterRollover = store.addVote("Notch", MilestonePeriod.MONTHLY);

        assertEquals(3, afterRollover.total());
        assertEquals(1, afterRollover.month());
        assertEquals(0, afterRollover.before());
    }

    @Test
    void capsTheOfflineQueuePerPlayer(@TempDir Path folder) {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());

        assertTrue(store.enqueue("Notch", "a.com", 2));
        assertTrue(store.enqueue("Notch", "b.com", 2));
        assertFalse(store.enqueue("Notch", "c.com", 2));

        assertEquals(2, store.queueSize("Notch"));
        assertEquals(List.of("a.com", "b.com"), store.drainQueue("Notch"));
        assertEquals(0, store.queueSize("Notch"));
    }

    @Test
    void treatsPlayerNamesCaseInsensitively(@TempDir Path folder) {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());

        store.enqueue("Notch", "a.com", 10);

        assertEquals(1, store.queueSize("notch"));
    }

    @Test
    void acceptsEachVoteIdOnlyOnce(@TempDir Path folder) {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());

        assertTrue(store.markHandled("vote-1"));
        assertFalse(store.markHandled("vote-1"));
        store.forgetHandled("vote-1");
        assertTrue(store.markHandled("vote-1"));
    }

    @Test
    void matchesAVotifierVoteToThePolledVote(@TempDir Path folder) {
        MovableClock clock = new MovableClock(Instant.parse("2026-05-05T12:00:00Z"));
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);
        Duration tolerance = Duration.ofMinutes(10);

        store.markVotifierVote("Notch");

        assertTrue(store.votifierHandled("Notch", Instant.parse("2026-05-05T11:57:00Z"), tolerance));
        assertTrue(store.votifierHandled("Notch", Instant.parse("2026-05-05T11:51:00Z"), tolerance));
        assertFalse(store.votifierHandled("Notch", Instant.parse("2026-05-05T11:45:00Z"), tolerance));
        assertFalse(store.votifierHandled("Other", Instant.parse("2026-05-05T11:57:00Z"), tolerance));
    }

    @Test
    void ignoresAVoteCastAfterTheVotifierMark(@TempDir Path folder) {
        MovableClock clock = new MovableClock(Instant.parse("2026-05-05T12:00:00Z"));
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);

        store.markVotifierVote("Notch");

        assertFalse(store.votifierHandled(
                "Notch", Instant.parse("2026-05-05T12:30:00Z"), Duration.ofMinutes(10)));
    }

    @Test
    void countsTheVotePartyAndStartsOverWhenItFires(@TempDir Path folder) {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());

        assertEquals(2, store.addPartyVote(3));
        assertEquals(1, store.addPartyVote(3));
        assertEquals(0, store.addPartyVote(3));
        assertEquals(2, store.addPartyVote(3));
    }

    @Test
    void survivesARestart(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("votes.yml");
        VoteStore store = new VoteStore(file, Clock.systemUTC());
        store.addVote("Notch", MilestonePeriod.MONTHLY);
        store.enqueue("Notch", "a.com", 10);
        store.markHandled("vote-1");
        store.flush();

        VoteStore reopened = new VoteStore(file, Clock.systemUTC());
        reopened.load();

        assertEquals(1, reopened.votes("Notch").total());
        assertEquals(1, reopened.queueSize("Notch"));
        assertFalse(reopened.markHandled("vote-1"));
    }

    private static final String BROKEN = "players: [unclosed";

    @Test
    void movesAnUnreadableFileAside(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("votes.yml");
        Files.writeString(file, BROKEN);
        Instant now = Instant.parse("2026-12-09T12:00:00Z");
        VoteStore store = new VoteStore(file, Clock.fixed(now, ZoneOffset.UTC));

        IOException error = assertThrows(IOException.class, store::load);

        Path aside = folder.resolve("votes.yml.broken-" + now.getEpochSecond());
        assertTrue(error.getMessage().contains(aside.getFileName().toString()), error.getMessage());
        assertEquals(BROKEN, Files.readString(aside));
        assertEquals(1, store.addVote("Notch", MilestonePeriod.MONTHLY).total());
        store.flush();
        assertTrue(Files.readString(file).contains("total: 1"));
    }

    @Test
    void remembersTheLastVotePerSiteAcrossARestart(@TempDir Path folder) throws IOException {
        MovableClock clock = new MovableClock(Instant.parse("2026-12-09T12:00:00Z"));
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);
        Instant cast = Instant.parse("2026-12-09T10:00:00Z");

        store.recordVote("Notch", "MinecraftVote.net", cast);
        store.recordVote("Notch", "other.net", Instant.parse("2026-12-09T13:00:00Z"));
        store.flush();
        VoteStore reopened = new VoteStore(folder.resolve("votes.yml"), clock);
        reopened.load();

        LastVotes last = reopened.lastVotes("notch");
        assertEquals(cast, last.site("minecraftvote.net"));
        assertEquals(clock.instant(), last.site("OTHER.NET"), "a cast time in the future counts as now");
        assertEquals(clock.instant(), last.last());
        assertEquals(LastVotes.NEVER, reopened.lastVotes("jeb_"));
    }

    @Test
    void forgetsSiteVotesAfterAMonthButKeepsTheLastVote(@TempDir Path folder) throws IOException {
        MovableClock clock = new MovableClock(Instant.parse("2026-11-01T12:00:00Z"));
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);
        store.recordVote("Notch", "minecraftvote.net", clock.instant());

        clock.set(Instant.parse("2026-12-09T12:00:00Z"));
        store.flush();
        VoteStore reopened = new VoteStore(folder.resolve("votes.yml"), clock);
        reopened.load();

        LastVotes last = reopened.lastVotes("Notch");
        assertNull(last.site("minecraftvote.net"));
        assertEquals(Instant.parse("2026-11-01T12:00:00Z"), last.last());
    }

    @Test
    void readsAVotesFileFromBeforeSiteTracking(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("votes.yml");
        Files.writeString(file, """
                party-votes: 3
                players:
                  notch:
                    total: 4
                    month: 2
                    month-key: '2026-12'
                    queue: [minecraftvote.net]
                    votifier-at: []
                    polled-at: []
                handled-votes: {}
                """);
        VoteStore store = new VoteStore(file, new MovableClock(Instant.parse("2026-12-09T12:00:00Z")));

        store.load();

        assertEquals(4, store.votes("Notch").total());
        assertEquals(1, store.queueSize("Notch"));
        assertEquals(LastVotes.NEVER, store.lastVotes("Notch"));
        assertEquals(List.of(new TopVoter("notch", 2)), store.topThisMonth(5));
    }

    @Test
    void writesNoSiteKeysForPlayersWithoutThem(@TempDir Path folder) throws IOException {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        store.enqueue("notch", "a.com", 5);

        store.flush();

        String written = Files.readString(folder.resolve("votes.yml"));
        assertFalse(written.contains("site-votes"));
        assertFalse(written.contains("last-vote"));
        assertFalse(written.contains("name:"));
    }

    @Test
    void capsTheNumberOfSitesPerPlayer(@TempDir Path folder) {
        MovableClock clock = new MovableClock(Instant.parse("2026-12-09T12:00:00Z"));
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);
        for (int site = 0; site < 40; site++) {
            store.recordVote("Notch", "site" + site + ".net", clock.instant().minusSeconds(100 - site));
        }

        LastVotes last = store.lastVotes("Notch");
        assertEquals(16, last.sites().size());
        assertNull(last.site("site0.net"));
        assertEquals(clock.instant().minusSeconds(61), last.site("site39.net"));
    }

    @Test
    void ranksTopVotersOfTheCurrentMonthWithTheirOwnSpelling(@TempDir Path folder) {
        MovableClock clock = new MovableClock(Instant.parse("2026-11-30T12:00:00Z"));
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);
        store.addVote("OldTimer", MilestonePeriod.MONTHLY);
        store.addVote("OldTimer", MilestonePeriod.MONTHLY);
        clock.set(Instant.parse("2026-12-09T12:00:00Z"));
        store.addVote("Notch", MilestonePeriod.MONTHLY);
        store.addVote("jeb_", MilestonePeriod.MONTHLY);
        store.addVote("jeb_", MilestonePeriod.MONTHLY);
        store.addVote("Alex", MilestonePeriod.MONTHLY);

        assertEquals(List.of(new TopVoter("jeb_", 2), new TopVoter("Alex", 1)), store.topThisMonth(2));
        assertEquals(3, store.topThisMonth(10).size(), "last month's votes do not count");
    }

    @Test
    void keepsTheNumbersOfAQueuedVoteAcrossARestart(@TempDir Path folder) throws IOException {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        QueuedVote numbered = new QueuedVote("minecraftvote.net", 1_700_000_000_000L,
                new NetworkCount(5, 2, 3, true, 77L));
        store.enqueue("Notch", numbered, 10);
        store.enqueue("Notch", "old.net", 10);
        store.flush();

        VoteStore reopened = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        reopened.load();

        assertEquals(List.of(numbered, QueuedVote.of("old.net")), reopened.drainQueuedVotes("Notch"));
    }

    @Test
    void keepsTheIdOfAQueuedVoteAcrossARestart(@TempDir Path folder) throws IOException {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        QueuedVote numbered = new QueuedVote("a.net", 1_700_000_000_000L, new NetworkCount(5, 2, 3, true, 77L), -9L);
        QueuedVote unnumbered = new QueuedVote("b.net", 1_700_000_000_000L, null, 123L);
        store.enqueue("Notch", numbered, 10);
        store.enqueue("Notch", unnumbered, 10);
        store.flush();

        String written = Files.readString(folder.resolve("votes.yml"));
        assertTrue(written.contains("a.net|1700000000000|5|2|77|3|1|-9"), written);
        assertTrue(written.contains("b.net|1700000000000|123"), written);

        VoteStore reopened = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        reopened.load();

        assertEquals(List.of(numbered, unnumbered), reopened.drainQueuedVotes("Notch"));
    }

    @Test
    void readsQueuedVotesOfOlderVersionsWithoutId(@TempDir Path folder) throws IOException {
        Files.writeString(folder.resolve("votes.yml"), """
                players:
                  notch:
                    queue:
                    - "a.net|1700000000000|5|2|77|3|1"
                    - "b.net|1700000000000"
                    - "c.net"
                """);
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        store.load();

        assertEquals(List.of(new QueuedVote("a.net", 1_700_000_000_000L, new NetworkCount(5, 2, 3, true, 77L)),
                new QueuedVote("b.net", 1_700_000_000_000L, null), QueuedVote.of("c.net")),
                store.drainQueuedVotes("Notch"));
    }

    @Test
    void remembersForwardedVoteIdsAcrossARestart(@TempDir Path folder) throws IOException {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        assertTrue(store.markForwarded("Notch", 5L));
        assertFalse(store.markForwarded("notch", 5L));
        assertTrue(store.markForwarded("Notch", 6L));
        store.forgetForwarded("Notch", 6L);
        store.flush();

        VoteStore reopened = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        reopened.load();

        assertFalse(reopened.markForwarded("Notch", 5L));
        assertTrue(reopened.markForwarded("Notch", 6L));
        assertTrue(reopened.markForwarded("Jeb", 5L), "ids belong to one player");
    }

    @Test
    void forgetsForwardedVoteIdsLongAfterThePlayersLastVote(@TempDir Path folder) throws IOException {
        MovableClock clock = new MovableClock(Instant.parse("2026-05-05T12:00:00Z"));
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);
        for (long id = 1; id <= 70; id++) {
            store.markForwarded("Notch", id);
        }
        assertTrue(store.markForwarded("Notch", 1L), "only the latest ids are kept");
        assertFalse(store.markForwarded("Notch", 70L));

        clock.set(Instant.parse("2026-07-06T12:00:00Z"));
        store.flush();
        VoteStore reopened = new VoteStore(folder.resolve("votes.yml"), clock);
        reopened.load();

        assertTrue(reopened.markForwarded("Notch", 70L));
    }

    @Test
    void remembersVotifierDeliveriesAcrossARestart(@TempDir Path folder) throws IOException {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        Instant castAt = Instant.now().minusSeconds(600);
        assertTrue(store.firstVotifierDelivery("Notch", "List.com", castAt));
        store.flush();

        VoteStore reopened = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        reopened.load();

        assertFalse(reopened.firstVotifierDelivery("notch", "list.com", castAt));
        assertTrue(reopened.firstVotifierDelivery("Notch", "list.com", castAt.plusMillis(1)));
    }

    @Test
    void aRetriedVotifierDeliveryStillMatchesThePolledVote(@TempDir Path folder) {
        MovableClock clock = new MovableClock(Instant.parse("2026-05-05T12:00:00Z"));
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);
        Instant castAt = Instant.parse("2026-05-05T10:30:00Z");

        assertTrue(store.firstSiteDelivery("Notch", true, castAt));

        assertFalse(store.firstSiteDelivery("Notch", false, castAt));
    }

    @Test
    void savesUrgentChangesOnly(@TempDir Path folder) throws IOException {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        store.flushUrgent();
        assertFalse(Files.exists(folder.resolve("votes.yml")));

        store.enqueue("Notch", "a.net", 10);
        store.flushUrgent();

        assertTrue(Files.readString(folder.resolve("votes.yml")).contains("a.net"));
    }

    @Test
    void removesOneExactQueuedVote(@TempDir Path folder) {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        QueuedVote first = new QueuedVote("a.net", 1L, new NetworkCount(1, 1, 1));
        QueuedVote second = new QueuedVote("a.net", 2L, new NetworkCount(2, 2, 2));
        store.enqueue("Notch", first, 10);
        store.enqueue("Notch", second, 10);

        store.removeQueued("Notch", second);

        assertEquals(List.of(first), store.drainQueuedVotes("Notch"));
    }

    @Test
    void aSyncForAPlayerWithoutVotesAddsNoRow(@TempDir Path folder) throws IOException {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());

        store.applySync(new NetworkSync("Visitor", 0, 0, 0, 0L, 0L, Map.of(), 0L, List.of()));
        store.flush();

        assertFalse(Files.readString(folder.resolve("votes.yml")).contains("visitor"));
        assertEquals(0L, store.networkVotes(), "now part of a network");
    }

    @Test
    void anUnchangedSyncDoesNotRewriteTheFile(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("votes.yml");
        VoteStore store = new VoteStore(file, Clock.systemUTC());
        long now = System.currentTimeMillis();
        NetworkSync sync = new NetworkSync("Notch", 3, 2, 1, now / 86_400_000L, now, Map.of("a.net", now), 5L,
                List.of());
        store.applySync(sync);
        store.flush();
        Files.writeString(file, "marker");

        store.applySync(sync);
        store.flush();

        assertEquals("marker", Files.readString(file));
    }
}
