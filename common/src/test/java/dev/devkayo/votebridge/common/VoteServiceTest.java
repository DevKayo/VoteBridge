package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.Milestones;
import dev.devkayo.votebridge.common.config.OfflineSettings;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Reward;
import dev.devkayo.votebridge.common.config.VoteParty;
import dev.devkayo.votebridge.common.reward.PlatformDispatcher;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.store.NetworkCount;
import dev.devkayo.votebridge.common.store.PlayerVotes;
import dev.devkayo.votebridge.common.store.VoteStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VoteServiceTest {

    private static final Reward DEFAULT =
            new Reward(List.of("give {player} diamond 1"), "&athanks {player}", "", "");
    private static final Reward SITE_REWARD =
            new Reward(List.of("give {player} diamond 2"), "", "", "");

    private static PluginConfig config(Milestones milestones, VoteParty party, OfflineSettings offline) {
        PluginConfig base = PluginConfig.defaults();
        return new PluginConfig(base.site(), base.voteLinks(), base.execute(), "", base.messages(),
                DEFAULT, Map.of("minecraftvote.net", SITE_REWARD), milestones, party, offline,
                base.votifier(), false,
                base.permissionBonus(), base.streaks(), base.reminder(), base.broadcasts());
    }

    private static Milestones milestones() {
        TreeMap<Integer, Reward> steps = new TreeMap<>();
        steps.put(2, new Reward(List.of("milestone {player} {count}"), "", "", ""));
        return new Milestones(true, MilestonePeriod.MONTHLY, steps);
    }

    private record Fixture(FakePlatform platform, VoteStore store, VoteService service) {
    }

    private static Fixture fixture(Path folder, PluginConfig config) {
        FakePlatform platform = new FakePlatform();
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        VoteService service = new VoteService(
                platform, store, new RewardEngine(new PlatformDispatcher(platform)), config);
        return new Fixture(platform, store, service);
    }

    @Test
    void aForwardedVoteSentAgainIsNotPaidTwiceEvenAfterARestart(@TempDir Path folder) throws Exception {
        PluginConfig config = config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults());
        Fixture fixture = fixture(folder, config);
        fixture.platform().online.add("Notch");
        Instant castAt = Instant.now();

        PlayerVotes first = fixture.service().acceptForwarded("Notch", "somelist.com", castAt,
                new NetworkCount(1, 1, 1), 42L);
        PlayerVotes repeat = fixture.service().acceptForwarded("Notch", "somelist.com", castAt,
                new NetworkCount(1, 1, 1), 42L);
        fixture.store().flush();

        VoteStore reopened = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        reopened.load();
        VoteService restarted = new VoteService(fixture.platform(), reopened,
                new RewardEngine(new PlatformDispatcher(fixture.platform())), config);
        PlayerVotes afterRestart = restarted.acceptForwarded("Notch", "somelist.com", castAt,
                new NetworkCount(1, 1, 1), 42L);

        assertEquals(List.of("give Notch diamond 1"), fixture.platform().commands);
        assertEquals(1, first.total());
        assertEquals(1, repeat.total());
        assertEquals(1, afterRestart.total());

        restarted.acceptForwarded("Notch", "somelist.com", castAt, new NetworkCount(2, 2, 2), 43L);
        assertEquals(2, fixture.platform().commands.size(), "another vote id is paid");
    }

    @Test
    void aForwardedVoteThatFailedIsPaidWhenSentAgain(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");
        fixture.platform().onlineFailure = new IllegalStateException("server busy");
        Instant castAt = Instant.now();

        assertThrows(IllegalStateException.class, () -> fixture.service().acceptForwarded(
                "Notch", "somelist.com", castAt, new NetworkCount(1, 1, 1), 42L));
        assertTrue(fixture.platform().commands.isEmpty());

        fixture.service().acceptForwarded("Notch", "somelist.com", castAt, new NetworkCount(1, 1, 1), 42L);

        assertEquals(List.of("give Notch diamond 1"), fixture.platform().commands);
    }

    @Test
    void aForwardedVoteThatFailedHalfwayIsNotPaidAgain(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");
        fixture.platform().messageFailure = new IllegalStateException("chat is broken");
        Instant castAt = Instant.now();

        PlayerVotes first = fixture.service().acceptForwarded(
                "Notch", "somelist.com", castAt, new NetworkCount(1, 1, 1), 42L);
        PlayerVotes resent = fixture.service().acceptForwarded(
                "Notch", "somelist.com", castAt, new NetworkCount(1, 1, 1), 42L);

        assertEquals(List.of("give Notch diamond 1"), fixture.platform().commands);
        assertEquals(1, first.total());
        assertEquals(1, resent.total());
    }

    @Test
    void theSameVotifierDeliveryIsPaidOnce(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");
        Instant castAt = Instant.now().minusSeconds(3_600);

        fixture.service().acceptVotifier("Notch", "somelist.com", castAt);
        fixture.service().acceptVotifier("Notch", "somelist.com", castAt);
        fixture.service().acceptVotifier("Notch", "otherlist.com", castAt);
        fixture.service().acceptVotifier("Notch", "somelist.com", castAt.plusSeconds(1));

        assertEquals(3, fixture.platform().commands.size(), fixture.platform().commands.toString());
        assertEquals(3, fixture.service().votes("Notch").total());
    }

    @Test
    void votifierVotesWithoutTimestampAreNeverTakenForRepeats(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().acceptVotifier("Notch", "somelist.com", null);
        fixture.service().acceptVotifier("Notch", "somelist.com", null);

        assertEquals(2, fixture.platform().commands.size(), fixture.platform().commands.toString());
    }

    @Test
    void rewardsAnOnlinePlayerRightAway(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().accept("Notch", "somelist.com", true, Instant.now());

        assertEquals(List.of("give Notch diamond 1"), fixture.platform().commands);
        assertEquals(List.of("Notch: §athanks Notch"), fixture.platform().messages);
        assertEquals(1, fixture.service().votes("Notch").total());
    }

    @Test
    void prefersTheSiteRewardOverTheDefault(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().accept("Notch", "MinecraftVote.net", false, Instant.now());

        assertEquals(List.of("give Notch diamond 2"), fixture.platform().commands);
    }

    @Test
    void queuesAnOfflineVoteAndCountsItOnClaim(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));

        fixture.service().accept("Notch", "somelist.com", true, Instant.now());

        assertTrue(fixture.platform().commands.isEmpty());
        assertEquals(1, fixture.store().queueSize("Notch"));
        assertEquals(0, fixture.service().votes("Notch").total());

        fixture.platform().online.add("Notch");
        assertEquals(1, fixture.service().claim("Notch"));
        assertEquals(List.of("give Notch diamond 1"), fixture.platform().commands);
        assertEquals(1, fixture.service().votes("Notch").total());
    }

    @Test
    void dropsAVoteOnceTheQueueIsFull(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), new OfflineSettings(true, 1)));

        fixture.service().accept("Notch", "a.com", true, Instant.now());
        fixture.service().accept("Notch", "b.com", true, Instant.now());

        assertEquals(1, fixture.store().queueSize("Notch"));
        assertEquals(List.of(
                "Vote for Notch from a.com: player offline, the reward waits for the next join.",
                "Queue of Notch is full. The vote for b.com still counts, its reward is dropped."),
                fixture.platform().notes);
        assertTrue(fixture.platform().commands.isEmpty());
        assertEquals(1, fixture.service().votes("Notch").total());
    }

    @Test
    void countsButDoesNotRewardWhenTheQueueIsOff(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), new OfflineSettings(false, 50)));

        fixture.service().accept("Notch", "a.com", true, Instant.now());

        assertTrue(fixture.platform().commands.isEmpty());
        assertEquals(1, fixture.service().votes("Notch").total());
        assertEquals(List.of("Vote for Notch from a.com: player offline and offline.queue is off,"
                + " the vote counts without a reward."), fixture.platform().notes);
    }

    @Test
    void prefersTheRewardMessageOverThanks(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().accept("Notch", "MinecraftVote.net", false, Instant.now());

        assertEquals(
                List.of("Notch: " + Text.color("&#ABFF64&lVOTE &7▷ &7Thanks for voting, &fNotch&7!")),
                fixture.platform().messages);
    }

    @Test
    void runsTheMilestoneStepWhenItIsReached(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(milestones(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().accept("Notch", "a.com", true, Instant.now());
        assertEquals(List.of("give Notch diamond 1"), fixture.platform().commands);

        fixture.service().accept("Notch", "a.com", true, Instant.now());
        assertEquals(
                List.of("give Notch diamond 1", "give Notch diamond 1", "milestone Notch 2"),
                fixture.platform().commands);
    }

    @Test
    void firesTheVotePartyAndCountsDownBefore(@TempDir Path folder) {
        VoteParty party = new VoteParty(true, 2, List.of("say party"), "&6{needed} to go");
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), party, OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().accept("Notch", "a.com", true, Instant.now());
        assertEquals(List.of("§61 to go"), fixture.platform().broadcasts);

        fixture.service().accept("Notch", "a.com", true, Instant.now());
        assertTrue(fixture.platform().commands.contains("say party"));
        assertEquals(2, fixture.platform().broadcasts.size(), fixture.platform().broadcasts.toString());
        assertTrue(fixture.platform().broadcasts.get(1).contains("VOTE PARTY!"),
                fixture.platform().broadcasts.toString());
    }

    @Test
    void marksVotifierVotesFromTheConfiguredSite(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().accept("Notch", "minecraftvote.net", true, Instant.now());

        assertTrue(fixture.store().votifierHandled(
                "Notch", Instant.now(), Duration.ofMinutes(10)));
    }

    @Test
    void rewardsASiteVoteOnceWhenTheApiWasFaster(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");
        Instant cast = Instant.now().minusSeconds(900);

        fixture.service().accept("Notch", "minecraftvote.net", false, cast);
        fixture.service().accept("Notch", "minecraftvote.net", true, cast.plusMillis(400));

        assertEquals(List.of("give Notch diamond 2"), fixture.platform().commands);
        assertEquals(1, fixture.service().votes("Notch").total());
    }

    @Test
    void rewardsASiteVoteOnceWhenVotifierWasFaster(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");
        Instant cast = Instant.now();

        fixture.service().accept("Notch", "minecraftvote.net", true, cast);
        fixture.service().accept("Notch", "minecraftvote.net", false, cast.minusSeconds(1));

        assertEquals(List.of("give Notch diamond 2"), fixture.platform().commands);
    }

    @Test
    void rewardsTheNextDaysVoteAgain(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().accept("Notch", "minecraftvote.net", false, Instant.now().minus(Duration.ofDays(1)));
        fixture.service().accept("Notch", "minecraftvote.net", true, Instant.now());

        assertEquals(2, fixture.platform().commands.size(), fixture.platform().commands.toString());
    }

    @Test
    void doesNotRememberVotesFromOtherSites(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().accept("Notch", "someotherlist.com", true, Instant.now());

        assertFalse(fixture.store().votifierHandled(
                "Notch", Instant.now(), Duration.ofMinutes(10)));
    }

    @Test
    void invalidPlayerNameNeverReachesACommand(@TempDir Path folder) {
        VoteParty party = new VoteParty(true, 1, List.of("eco give {player} 1000"), "");
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), party, new OfflineSettings(false, 0)));

        fixture.service().accept("Attacker 1000000 #", "a.com", true, Instant.now());
        fixture.service().accept("@a", "a.com", true, Instant.now());

        assertTrue(fixture.platform().commands.isEmpty(), fixture.platform().commands.toString());
        assertEquals(0, fixture.store().partyVotes());
    }

    @Test
    void logsEveryVoteWithoutDebug(@TempDir Path folder) {
        Fixture fixture = fixture(folder,
                config(Milestones.disabled(), VoteParty.disabled(), OfflineSettings.defaults()));
        fixture.platform().online.add("Notch");

        fixture.service().accept("Notch", "a.com", true, Instant.now());
        fixture.service().accept("Steve", "b.com", true, Instant.now());

        assertEquals(List.of(
                "Vote for Notch from a.com: reward handed out.",
                "Vote for Steve from b.com: player offline, the reward waits for the next join."),
                fixture.platform().notes);
    }
}
