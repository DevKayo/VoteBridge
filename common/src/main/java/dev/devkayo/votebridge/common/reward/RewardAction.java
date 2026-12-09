package dev.devkayo.votebridge.common.reward;

import java.util.List;

/** A reward with all placeholders filled in. */
public record RewardAction(
        String player,
        String site,
        List<String> commands,
        String message,
        String broadcast,
        String sound) {

    public RewardAction {
        commands = List.copyOf(commands);
    }
}
