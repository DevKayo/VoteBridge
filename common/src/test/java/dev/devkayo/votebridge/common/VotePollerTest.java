package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Reward;
import dev.devkayo.votebridge.common.reward.PlatformDispatcher;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.site.RemoteVote;
import dev.devkayo.votebridge.common.site.SiteException;
import dev.devkayo.votebridge.common.site.VoteApi;
import dev.devkayo.votebridge.common.site.VotePoller;
import dev.devkayo.votebridge.common.store.VoteStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VotePollerTest {

    private static final String SITE = "minecraftvote.net";

    private static final class RecordingSink implements VoteSink {

        final List<String> accepted = new ArrayList<>();
        boolean fail;

        @Override
        public void accept(String player, String site, boolean fromVotifier, Instant castAt) {
            if (fail) {
                throw new IllegalStateException("reward failed");
            }
            accepted.add(player + "@" + site);
        }

        @Override
        public int claim(String player) {
            return 0;
        }
    }

    private static final class FakeApi implements VoteApi {

        final List<String> claims = new ArrayList<>();
        List<RemoteVote> votes = List.of();
        IOException pollError;
        IOException claimError;

        @Override
        public List<RemoteVote> unclaimedVotes() throws IOException {
            if (pollError != null) {
                throw pollError;
            }
            return votes;
        }

        @Override
        public int claim(String username) throws IOException {
            claims.add(username);
            if (claimError != null) {
                throw claimError;
            }
            return 1;
        }
    }

    private static RemoteVote vote(String id, String player) {
        return new RemoteVote(id, player, Instant.parse("2026-05-05T12:00:00Z"), false);
    }

    private record Fixture(FakePlatform platform, VoteStore store, RecordingSink sink,
            FakeApi api, VotePoller poller) {
    }

    private static Fixture fixture(Path folder) {
        FakePlatform platform = new FakePlatform();
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        RecordingSink sink = new RecordingSink();
        FakeApi api = new FakeApi();
        return new Fixture(platform, store, sink, api,
                new VotePoller(platform, store, sink, api, SITE, false));
    }

    @Test
    void rewardsAVoteAndOnlyThenClaimsIt(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().votes = List.of(vote("v1", "Notch"));

        fixture.poller().run();

        assertEquals(List.of("Notch@" + SITE), fixture.sink().accepted);
        assertEquals(List.of("Notch"), fixture.api().claims);
    }

    @Test
    void aVoteTheServerNeverRanIsRewardedByTheNextPoll(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().votes = List.of(vote("v1", "Notch"));
        fixture.platform().dropSync = true;

        fixture.poller().run();

        assertTrue(fixture.sink().accepted.isEmpty());
        assertTrue(fixture.api().claims.isEmpty());

        fixture.platform().dropSync = false;
        fixture.poller().run();

        assertEquals(List.of("Notch@" + SITE), fixture.sink().accepted);
        assertEquals(List.of("Notch"), fixture.api().claims);
    }

    @Test
    void aTaskRefusedOnShutdownLosesNoVote(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().votes = List.of(vote("v1", "Notch"));
        fixture.platform().syncFailure = new IllegalStateException("plugin is disabled");

        fixture.poller().run();

        assertTrue(fixture.sink().accepted.isEmpty());
        assertTrue(fixture.store().markHandled("v1"), "the vote must not be marked as handled");
        fixture.store().forgetHandled("v1");

        fixture.platform().syncFailure = null;
        fixture.poller().run();

        assertEquals(List.of("Notch@" + SITE), fixture.sink().accepted);
    }

    @Test
    void neverRewardsTheSameVoteIdTwice(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().votes = List.of(vote("v1", "Notch"));

        fixture.poller().run();
        fixture.poller().run();

        assertEquals(1, fixture.sink().accepted.size());
    }

    @Test
    void claimsAgainWhenTheFirstClaimFailed(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().votes = List.of(vote("v1", "Notch"));
        fixture.api().claimError = new IOException("offline");

        fixture.poller().run();
        fixture.api().claimError = null;
        fixture.poller().run();

        assertEquals(1, fixture.sink().accepted.size());
        assertEquals(List.of("Notch", "Notch"), fixture.api().claims);
    }

    @Test
    void doesNotClaimAVoteItCouldNotReward(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().votes = List.of(vote("v1", "Notch"));
        fixture.sink().fail = true;

        fixture.poller().run();

        assertTrue(fixture.api().claims.isEmpty());

        fixture.sink().fail = false;
        fixture.poller().run();

        assertEquals(List.of("Notch@" + SITE), fixture.sink().accepted);
        assertEquals(List.of("Notch"), fixture.api().claims);
    }

    @Test
    void groupsTheVotesOfOnePlayerIntoOneClaim(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().votes = List.of(vote("v1", "Notch"), vote("v2", "Notch"), vote("v3", "Jeb"));

        fixture.poller().run();

        assertEquals(3, fixture.sink().accepted.size());
        assertEquals(List.of("Notch", "Jeb"), fixture.api().claims);
    }

    @Test
    void stopsForeverWhenTheKeyIsRejected(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().pollError = new SiteException(401, "Unauthorized");

        fixture.poller().run();
        fixture.api().pollError = null;
        fixture.api().votes = List.of(vote("v1", "Notch"));
        fixture.poller().run();

        assertTrue(fixture.sink().accepted.isEmpty());
        assertEquals(1, fixture.platform().notes.size());
    }

    @Test
    void logsAnOutageOnceAndBacksOff(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().pollError = new IOException("connection refused");

        for (int run = 0; run < 6; run++) {
            fixture.poller().run();
        }

        assertEquals(1, fixture.platform().notes.size());
    }

    @Test
    void recoversAfterAnOutage(@TempDir Path folder) {
        Fixture fixture = fixture(folder);
        fixture.api().pollError = new IOException("connection refused");
        fixture.poller().run();
        fixture.api().pollError = null;
        fixture.api().votes = List.of(vote("v1", "Notch"));

        fixture.poller().run();
        assertTrue(fixture.sink().accepted.isEmpty());

        fixture.poller().run();
        assertEquals(List.of("Notch@" + SITE), fixture.sink().accepted);
    }

    @Test
    void claimsWithoutRewardingAVoteVotifierDelivered(@TempDir Path folder) {
        FakePlatform platform = new FakePlatform();
        platform.online.add("Notch");
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        VoteService service = new VoteService(platform, store,
                new RewardEngine(new PlatformDispatcher(platform)), rewardingConfig());
        FakeApi api = new FakeApi();

        service.accept("Notch", SITE, true, Instant.now());
        int commandsAfterVotifier = platform.commands.size();

        api.votes = List.of(new RemoteVote("v1", "Notch", Instant.now().minusSeconds(90), false));
        new VotePoller(platform, store, service, api, SITE, false).run();

        assertEquals(commandsAfterVotifier, platform.commands.size());
        assertEquals(List.of("Notch"), api.claims);
        assertEquals(1, service.votes("Notch").total());
    }

    @Test
    void rewardsAPolledVoteWithoutVotifierMatch(@TempDir Path folder) {
        FakePlatform platform = new FakePlatform();
        platform.online.add("Notch");
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        VoteService service = new VoteService(platform, store,
                new RewardEngine(new PlatformDispatcher(platform)), rewardingConfig());
        FakeApi api = new FakeApi();
        api.votes = List.of(new RemoteVote("v1", "Notch", Instant.now().minusSeconds(90), false));

        new VotePoller(platform, store, service, api, SITE, false).run();

        assertEquals(List.of("give Notch diamond 1"), platform.commands);
        assertFalse(api.claims.isEmpty());
    }

    private static PluginConfig rewardingConfig() {
        PluginConfig base = PluginConfig.defaults();
        return new PluginConfig(base.site(), base.voteLinks(), base.execute(), "", base.messages(),
                new Reward(List.of("give {player} diamond 1"), "", "", ""), Map.of(),
                base.milestones(), base.voteParty(), base.offline(), base.votifier(), false,
                base.permissionBonus(), base.streaks(), base.reminder(), base.broadcasts());
    }
}
