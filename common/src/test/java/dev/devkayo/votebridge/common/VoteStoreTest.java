package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import dev.devkayo.votebridge.common.config.MilestonePeriod;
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
}
