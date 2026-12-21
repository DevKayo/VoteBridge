package dev.devkayo.votebridge.common;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import dev.devkayo.votebridge.common.config.Broadcasts;
import dev.devkayo.votebridge.common.config.Milestones;
import dev.devkayo.votebridge.common.config.OfflineSettings;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Reward;
import dev.devkayo.votebridge.common.config.VoteParty;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.store.NetworkCount;
import dev.devkayo.votebridge.common.store.NetworkSync;
import dev.devkayo.votebridge.common.store.PlayerVotes;
import dev.devkayo.votebridge.common.store.QueuedVote;
import dev.devkayo.votebridge.common.store.VoteCounts;
import dev.devkayo.votebridge.common.store.VoteStore;

/** Counts votes and hands out rewards, milestones, the vote party and the offline queue. */
public final class VoteService implements VoteSink {

    private final Platform platform;
    private final VoteStore store;
    private final RewardEngine engine;
    private final Clock clock;
    private final Map<String, Long> lastBroadcast = new HashMap<>();
    private volatile PluginConfig config;
    private volatile boolean stopping;

    public VoteService(Platform platform, VoteStore store, RewardEngine engine, PluginConfig config) {
        this(platform, store, engine, config, Clock.systemUTC());
    }

    public VoteService(Platform platform, VoteStore store, RewardEngine engine, PluginConfig config, Clock clock) {
        this.platform = platform;
        this.store = store;
        this.engine = engine;
        this.config = config;
        this.clock = clock;
    }

    public PluginConfig config() {
        return config;
    }

    public void config(PluginConfig replacement) {
        this.config = replacement;
    }

    /**
     * From now on votes go to the queue even for players who are online: while a
     * server shuts down it accepts no new tasks, so a reward could not be run.
     */
    public void holdRewards() {
        stopping = true;
    }

    public VoteStore store() {
        return store;
    }

    @Override
    public void accept(String player, String site, boolean fromVotifier, Instant castAt) {
        if (!VoteInput.validPlayer(player)) {
            VoteInput.reportRejected(platform, player, site);
            return;
        }
        String source = VoteInput.site(site);
        if (source.equalsIgnoreCase(config.site().host()) && !store.firstSiteDelivery(player, fromVotifier, castAt)) {
            platform.info("Vote for " + player + " from " + source + ": already rewarded the other way, skipped.");
            return;
        }
        store.recordVote(player, source, castAt);
        handleVote(player, source, castAt, null);
    }

    @Override
    public void acceptTest(String player, String site) {
        if (!VoteInput.validPlayer(player)) {
            VoteInput.reportRejected(platform, player, site);
            return;
        }
        String source = VoteInput.site(site);
        store.recordVote(player, source, clock.instant());
        handleVote(player, source, clock.instant(), null);
    }

    @Override
    public void acceptVotifier(String player, String site, Instant sent) {
        if (sent != null && VoteInput.validPlayer(player)
                && !store.firstVotifierDelivery(player, VoteInput.site(site), sent)) {
            platform.info("Vote for " + player + " from " + VoteInput.site(site) + ": the site sent the same"
                    + " vote again over Votifier, skipped.");
            return;
        }
        accept(player, site, true, sent == null ? clock.instant() : sent);
    }

    /**
     * The proxy already checked the vote and gave it its numbers; they replace the
     * local counting. A resend of a vote handled here before only reports the counts.
     */
    @Override
    public PlayerVotes acceptForwarded(String player, String site, Instant castAt, NetworkCount count, long id) {
        if (!VoteInput.validPlayer(player)) {
            VoteInput.reportRejected(platform, player, site);
            return PlayerVotes.NONE;
        }
        String source = VoteInput.site(site);
        if (!store.markForwarded(player, id)) {
            platform.info("Vote for " + player + " from " + source + ": the proxy sent it again because the"
                    + " confirmation did not reach it. It was already handled here, so it is not paid twice.");
            return store.votes(player);
        }
        PlayerVotes before = store.votes(player);
        try {
            store.recordVote(player, source, castAt);
            handleVote(player, source, castAt, count);
        } catch (RuntimeException error) {
            PlayerVotes after = store.votes(player);
            if (after.total() == before.total() && after.queued() == before.queued()) {
                store.forgetForwarded(player, id);
                throw error;
            }
            // Counted and partly paid out: a resend would pay the rest twice.
            platform.warn("The vote for " + player + " from " + source + " was counted, but handing out its"
                    + " reward failed partway. It is not repeated, so nothing is paid twice.", error);
        }
        return store.votes(player);
    }

    @Override
    public void applySync(NetworkSync sync) {
        store.applySync(sync);
    }

    private void handleVote(String player, String site, Instant castAt, NetworkCount count) {
        String vote = "Vote for " + player + " from " + site;
        // Without a readable config.yml nobody knows the reward, so the vote waits for the fixed one.
        boolean hold = stopping || config.isFallback();
        if (!hold && platform.isOnline(player)) {
            platform.info(vote + ": reward handed out.");
            award(player, site, true, count);
            return;
        }
        OfflineSettings offline = config.offline();
        if ((hold || offline.queue()) && store.enqueue(player, new QueuedVote(site, castAt.toEpochMilli(), count),
                hold ? Integer.MAX_VALUE : offline.maxPerPlayer())) {
            platform.info(vote + (hold ? ": saved, the reward waits for the next join."
                    : ": player offline, the reward waits for the next join."));
            return;
        }
        if (offline.queue()) {
            platform.info("Queue of " + player + " is full. The vote for " + site
                    + " still counts, its reward is dropped.");
        } else {
            platform.info(vote + ": player offline and offline.queue is off, the vote counts without a reward.");
        }
        award(player, site, false, count);
    }

    @Override
    public int claim(String player) {
        // Without a readable config.yml there are no rewards to pay; the votes wait until it is fixed.
        if (config.isFallback()) {
            return 0;
        }
        List<QueuedVote> queued = store.drainQueuedVotes(player);
        for (QueuedVote vote : queued) {
            award(player, vote.site(), true, vote.count());
        }
        return queued.size();
    }

    /** Votes towards the next vote party; on a network the proxy's sequence decides. */
    public int partyVotes() {
        long sequence = store.networkVotes();
        if (sequence < 0) {
            return store.partyVotes();
        }
        return (int) (sequence % config.voteParty().votesNeeded());
    }

    @Override
    public PlayerVotes votes(String player) {
        return store.votes(player);
    }

    public String message(String key, Map<String, String> values) {
        return config.messages().render(key, values);
    }

    public String message(String key) {
        return message(key, Map.of());
    }

    public List<String> voteLinks() {
        return config.shownVoteLinks();
    }

    // With deliver false the vote is counted but the player gets no reward. A count from the
    // proxy replaces local counting, so totals and milestones agree on every backend.
    private void award(String player, String site, boolean deliver, NetworkCount count) {
        Milestones milestones = config.milestones();
        VoteCounts counts = count == null
                ? store.addVote(player, milestones.period())
                : store.applyNetworkCount(player, count, milestones.period());
        Map<String, String> values = values(player, site, counts);
        String prefix = config.messages().prefix();

        if (deliver) {
            boolean announce = broadcastAllowed(player);
            boolean announced = engine.give(player, site, withFallbackMessage(config.rewardFor(site)), values, prefix, announce);

            for (Map.Entry<String, Reward> bonus : config.permissionBonus().entrySet()) {
                if (platform.hasPermission(player, bonus.getKey())) {
                    announced |= engine.give(player, site, bonus.getValue(), values, prefix, announce);
                }
            }
            if (announced) {
                synchronized (lastBroadcast) {
                    lastBroadcast.put(player.toLowerCase(Locale.ROOT), clock.millis());
                }
            }

            for (Map.Entry<Integer, Reward> step
                    : milestones.crossed(counts.before(), counts.after()).entrySet()) {
                Map<String, String> stepValues = new HashMap<>(values);
                stepValues.put("count", String.valueOf(step.getKey()));
                engine.give(player, site, step.getValue(), stepValues, prefix, config.broadcasts().enabled());
            }

            Reward streakStep = counts.streakGrew() ? config.streaks().reached(counts.streak()) : null;
            if (streakStep != null) {
                Map<String, String> stepValues = new HashMap<>(values);
                stepValues.put("count", String.valueOf(counts.streak()));
                engine.give(player, site, streakStep, stepValues, prefix, config.broadcasts().enabled());
            }
        }

        party(player, site, values, count);
    }

    /**
     * Vote broadcasts can be switched off, and after one broadcast the same
     * player's further votes stay quiet for the cooldown, so a player voting on
     * five sites in a row is announced once.
     */
    private boolean broadcastAllowed(String player) {
        Broadcasts broadcasts = config.broadcasts();
        if (!broadcasts.enabled()) {
            return false;
        }
        long cooldown = broadcasts.cooldownSeconds() * 1000L;
        if (cooldown == 0) {
            return true;
        }
        long now = clock.millis();
        String key = player.toLowerCase(Locale.ROOT);
        synchronized (lastBroadcast) {
            lastBroadcast.values().removeIf(at -> now - at >= cooldown);
            return !lastBroadcast.containsKey(key);
        }
    }

    private Reward withFallbackMessage(Reward reward) {
        if (!reward.message().isEmpty()) {
            return reward;
        }
        String thanks = config.messages().raw("thanks");
        return thanks.isEmpty()
                ? reward
                : reward.withMessage(thanks);
    }

    // On a network every vote has its own place in the proxy's sequence, so exactly one backend
    // sees the vote that completes the party, as long as all use the same votes-needed.
    private void party(String player, String site, Map<String, String> values, NetworkCount count) {
        VoteParty voteParty = config.voteParty();
        if (!voteParty.enabled()) {
            return;
        }
        int needed = voteParty.votesNeeded();
        int missing = count == null
                ? store.addPartyVote(needed)
                : (int) ((needed - count.sequence() % needed) % needed);
        Map<String, String> partyValues = new HashMap<>(values);
        partyValues.put("needed", String.valueOf(missing));
        if (missing == 0) {
            Reward started = new Reward(
                    voteParty.commands(), "", config.messages().raw("party-started"), "");
            engine.give(player, site, started, partyValues, config.messages().prefix());
        } else if (!voteParty.broadcast().isEmpty() && config.broadcasts().enabled()) {
            String text = Text.render(voteParty.broadcast(), partyValues);
            platform.sync(() -> platform.broadcast(text));
        }
    }

    private Map<String, String> values(String player, String site, VoteCounts counts) {
        Map<String, String> values = new HashMap<>();
        values.put("player", player);
        values.put("site", site);
        values.put("votes", String.valueOf(counts.total()));
        values.put("votes_month", String.valueOf(counts.month()));
        values.put("streak", String.valueOf(counts.streak()));
        values.put("count", "1");
        values.put("needed", "0");
        values.put("prefix", config.messages().prefix());
        return values;
    }
}
