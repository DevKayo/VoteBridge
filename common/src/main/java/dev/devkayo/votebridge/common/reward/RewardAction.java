package dev.devkayo.votebridge.common.reward;

import java.util.List;

/** A reward with all placeholders filled in. */
public record RewardAction(
        String player,
        String site,
        List<String> commands,
        String message,
        String broadcast,
        String sound,
        String title,
        String subtitle,
        String actionbar) {

    public RewardAction {
        commands = List.copyOf(commands);
    }

    public RewardAction(String player, String site, List<String> commands, String message, String broadcast,
            String sound) {
        this(player, site, commands, message, broadcast, sound, "", "", "");
    }

    boolean isEmpty() {
        return commands.isEmpty() && message.isEmpty() && broadcast.isEmpty() && title.isEmpty()
                && subtitle.isEmpty() && actionbar.isEmpty();
    }
}
