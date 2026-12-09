package dev.devkayo.votebridge.common.config;

import java.util.List;

public record VoteParty(boolean enabled, int votesNeeded, List<String> commands, String broadcast) {

    public VoteParty {
        commands = List.copyOf(commands);
        broadcast = broadcast == null ? "" : broadcast;
        votesNeeded = Math.max(1, votesNeeded);
    }

    public static VoteParty disabled() {
        return new VoteParty(false, 50, List.of(), "");
    }
}
