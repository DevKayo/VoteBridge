package dev.devkayo.votebridge.proxy.bungee;

import com.vexsoftware.votifier.bungee.events.VotifierEvent;
import com.vexsoftware.votifier.model.Vote;
import java.time.Instant;
import dev.devkayo.votebridge.common.VoteInput;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.event.EventHandler;
import dev.devkayo.votebridge.proxy.ProxyRuntime;

/**
 * Votes from an installed NuVotifier. Ignored unless NuVotifier owns the port,
 * otherwise the built-in listener would count each vote twice.
 */
final class BungeeVotifierListener implements Listener {

    private final ProxyRuntime runtime;

    BungeeVotifierListener(ProxyRuntime runtime) {
        this.runtime = runtime;
    }

    @EventHandler
    public void onVote(VotifierEvent event) {
        if (!runtime.nuVotifierActive()) {
            return;
        }
        Vote vote = event.getVote();
        String player = vote.getUsername();
        if (player == null || player.isBlank()) {
            return;
        }
        runtime.sink().acceptVotifier(player.trim(), vote.getServiceName(),
                VoteInput.sentCastAt(vote.getTimeStamp(), Instant.now()));
    }
}
