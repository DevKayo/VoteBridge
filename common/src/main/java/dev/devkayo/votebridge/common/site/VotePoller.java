package dev.devkayo.votebridge.common.site;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.Debug;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.VoteSink;
import dev.devkayo.votebridge.common.store.VoteStore;

/**
 * Polls the site for unclaimed votes, such as those cast while the server was
 * down. A vote is claimed on the site only after it was rewarded or queued.
 */
public final class VotePoller implements Runnable {

    private static final int MAX_BACKOFF = 8;

    private final Platform platform;
    private final VoteSink sink;
    private final VoteStore store;
    private final VoteApi api;
    private final String site;
    private final boolean debug;

    private int skipRuns;
    private int backoff;
    private boolean pollFailureLogged;
    private volatile boolean claimFailureLogged;
    private volatile boolean stopped;

    public VotePoller(Platform platform, VoteStore store, VoteSink sink, VoteApi api, String site,
            boolean debug) {
        this.platform = platform;
        this.store = store;
        this.sink = sink;
        this.api = api;
        this.site = site;
        this.debug = debug;
    }

    @Override
    public void run() {
        if (stopped) {
            return;
        }
        if (skipRuns > 0) {
            skipRuns--;
            return;
        }
        try {
            reward(api.unclaimedVotes());
            backoff = 0;
            pollFailureLogged = false;
        } catch (SiteException error) {
            if (error.rejected()) {
                stopped = true;
                platform.info("The site rejected the API key, so votes cast while the server was down are not"
                        + " recovered until site.key is fixed and /vb reload is run. Votifier votes keep"
                        + " working.");
            } else {
                failed("The site API answered with an error (" + error.getMessage() + "). Votes and rewards"
                        + " are not affected; the next poll tries again.");
            }
        } catch (IOException | RuntimeException error) {
            failed("Could not reach the site API: " + error.getMessage());
        }
    }

    private void reward(List<RemoteVote> votes) {
        Map<String, List<RemoteVote>> byPlayer = new LinkedHashMap<>();
        for (RemoteVote vote : votes) {
            byPlayer.computeIfAbsent(vote.username(), ignored -> new ArrayList<>()).add(vote);
        }
        byPlayer.forEach(this::rewardPlayer);
    }

    // Votes are marked handled only inside the task, so a task that never runs (the server
    // shuts down first) leaves them unclaimed for the next poll instead of losing them.
    private void rewardPlayer(String player, List<RemoteVote> votes) {
        try {
            platform.sync(() -> {
                boolean complete = true;
                for (RemoteVote vote : votes) {
                    if (!store.markHandled(vote.id())) {
                        continue;
                    }
                    try {
                        Debug.vote(platform, debug, "the site API", player, site);
                        sink.accept(player, site, false, vote.createdAt());
                    } catch (RuntimeException error) {
                        store.forgetHandled(vote.id());
                        complete = false;
                        platform.warn("Could not reward the polled vote of " + player, error);
                    }
                }
                if (complete) {
                    platform.async(() -> claim(player));
                }
            });
        } catch (RuntimeException shuttingDown) {
            platform.info("The polled votes of " + player + " could not be handed to the server, which is"
                    + " probably shutting down. They stay unclaimed on the site and are fetched again.");
        }
    }

    private void claim(String player) {
        try {
            // The site forgets a claimed vote, so it has to be on the disk here first.
            store.persist();
            api.claim(player);
            claimFailureLogged = false;
        } catch (IOException | RuntimeException error) {
            if (!claimFailureLogged) {
                claimFailureLogged = true;
                platform.info("Rewarded the votes of " + player + " but could not mark them claimed"
                        + " on the site: " + error.getMessage() + ". They stay marked here, so they"
                        + " will not be rewarded twice. Logged once per outage.");
            }
        }
    }

    private void failed(String message) {
        backoff = Math.min(MAX_BACKOFF, backoff == 0 ? 1 : backoff * 2);
        skipRuns = backoff;
        if (!pollFailureLogged) {
            pollFailureLogged = true;
            platform.info(message + " Retrying later, this is logged once per outage.");
        }
    }
}
