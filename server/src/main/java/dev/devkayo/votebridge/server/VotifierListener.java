package dev.devkayo.votebridge.server;

import com.vexsoftware.votifier.model.Vote;
import com.vexsoftware.votifier.model.VotifierEvent;
import java.time.Instant;
import dev.devkayo.votebridge.common.VoteInput;
import dev.devkayo.votebridge.common.VoteService;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Votes from an installed NuVotifier. Ignored unless NuVotifier owns the port,
 * otherwise the built-in listener would count each vote twice.
 */
final class VotifierListener implements Listener {

    private final VoteBridgePlugin plugin;
    private final VoteService service;

    VotifierListener(VoteBridgePlugin plugin, VoteService service) {
        this.plugin = plugin;
        this.service = service;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onVote(VotifierEvent event) {
        // With an unreadable config.yml the mode is unknown, and NuVotifier has already confirmed the
        // vote to the site, so it is queued instead of dropped.
        if (!plugin.nuVotifierActive() && !service.config().isFallback()) {
            return;
        }
        Vote vote = event.getVote();
        String player = vote.getUsername();
        if (player == null || player.isBlank()) {
            return;
        }
        service.acceptVotifier(player.trim(), vote.getServiceName(),
                VoteInput.sentCastAt(vote.getTimeStamp(), Instant.now()));
    }
}
