package dev.devkayo.votebridge.common;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.config.Milestones;
import dev.devkayo.votebridge.common.config.OfflineSettings;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Reward;
import dev.devkayo.votebridge.common.config.VoteParty;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.store.PlayerVotes;
import dev.devkayo.votebridge.common.store.VoteCounts;
import dev.devkayo.votebridge.common.store.VoteStore;

/** Counts votes and hands out rewards, milestones, the vote party and the offline queue. */
public final class VoteService implements VoteSink {

    private final Platform platform;
    private final VoteStore store;
    private final RewardEngine engine;
    private volatile PluginConfig config;

    public VoteService(Platform platform, VoteStore store, RewardEngine engine, PluginConfig config) {
        this.platform = platform;
        this.store = store;
        this.engine = engine;
        this.config = config;
    }

    public PluginConfig config() {
        return config;
    }

    public void config(PluginConfig replacement) {
        this.config = replacement;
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
        if (fromVotifier) {
            if (source.equalsIgnoreCase(config.site().host())) {
                store.markVotifierVote(player);
            }
        } else if (source.equalsIgnoreCase(config.site().host())
                && store.votifierHandled(player, castAt, VoteStore.SAME_VOTE)) {
            return;
        }
        handleVote(player, source);
    }

    private void handleVote(String player, String site) {
        String vote = "Vote for " + player + " from " + site;
        if (platform.isOnline(player)) {
            platform.info(vote + ": reward handed out.");
            award(player, site, true);
            return;
        }
        OfflineSettings offline = config.offline();
        if (offline.queue() && store.enqueue(player, site, offline.maxPerPlayer())) {
            platform.info(vote + ": player offline, the reward waits for the next join.");
            return;
        }
        if (offline.queue()) {
            platform.info("Queue of " + player + " is full. The vote for " + site
                    + " still counts, its reward is dropped.");
        } else {
            platform.info(vote + ": player offline and offline.queue is off, the vote counts without a reward.");
        }
        award(player, site, false);
    }

    @Override
    public int claim(String player) {
        List<String> queued = store.drainQueue(player);
        for (String site : queued) {
            award(player, site, true);
        }
        return queued.size();
    }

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

    // With deliver false the vote is counted but the player gets no reward.
    private void award(String player, String site, boolean deliver) {
        Milestones milestones = config.milestones();
        VoteCounts counts = store.addVote(player, milestones.period());
        Map<String, String> values = values(player, site, counts);
        String prefix = config.messages().prefix();

        if (deliver) {
            engine.give(player, site, withFallbackMessage(config.rewardFor(site)), values, prefix);

            for (Map.Entry<Integer, Reward> step
                    : milestones.crossed(counts.before(), counts.after()).entrySet()) {
                Map<String, String> stepValues = new HashMap<>(values);
                stepValues.put("count", String.valueOf(step.getKey()));
                engine.give(player, site, step.getValue(), stepValues, prefix);
            }
        }

        party(player, site, values);
    }

    private Reward withFallbackMessage(Reward reward) {
        if (!reward.message().isEmpty()) {
            return reward;
        }
        String thanks = config.messages().raw("thanks");
        return thanks.isEmpty()
                ? reward
                : new Reward(reward.commands(), thanks, reward.broadcast(), reward.sound());
    }

    private void party(String player, String site, Map<String, String> values) {
        VoteParty voteParty = config.voteParty();
        if (!voteParty.enabled()) {
            return;
        }
        int missing = store.addPartyVote(voteParty.votesNeeded());
        Map<String, String> partyValues = new HashMap<>(values);
        partyValues.put("needed", String.valueOf(missing));
        if (missing == 0) {
            Reward started = new Reward(
                    voteParty.commands(), "", config.messages().raw("party-started"), "");
            engine.give(player, site, started, partyValues, config.messages().prefix());
        } else if (!voteParty.broadcast().isEmpty()) {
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
        values.put("count", "1");
        values.put("needed", "0");
        values.put("prefix", config.messages().prefix());
        return values;
    }
}
