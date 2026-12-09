package dev.devkayo.votebridge.common.config;

import java.util.List;

/**
 * What a vote, milestone or streak step hands out.
 *
 * @param chance extras that are rolled one by one on every payout
 * @param random a pool of which exactly one entry is picked by weight
 */
public record Reward(List<String> commands, String message, String broadcast, String sound, String title,
        String subtitle, String actionbar, List<ChanceReward> chance, List<WeightedReward> random) {

    public static final Reward NONE = new Reward(List.of(), "", "", "");

    public Reward {
        commands = List.copyOf(commands);
        message = message == null ? "" : message;
        broadcast = broadcast == null ? "" : broadcast;
        sound = sound == null ? "" : sound;
        title = title == null ? "" : title;
        subtitle = subtitle == null ? "" : subtitle;
        actionbar = actionbar == null ? "" : actionbar;
        chance = List.copyOf(chance);
        random = List.copyOf(random);
    }

    public Reward(List<String> commands, String message, String broadcast, String sound) {
        this(commands, message, broadcast, sound, "", "", "", List.of(), List.of());
    }

    public Reward withMessage(String replacement) {
        return new Reward(commands, replacement, broadcast, sound, title, subtitle, actionbar, chance, random);
    }

    public boolean isEmpty() {
        return commands.isEmpty() && message.isEmpty() && broadcast.isEmpty() && title.isEmpty()
                && subtitle.isEmpty() && actionbar.isEmpty() && chance.isEmpty() && random.isEmpty();
    }

    /** An extra paid with probability {@code chance}, between 0 and 1. */
    public record ChanceReward(double chance, Reward reward) {
    }

    /** One entry of a random pool; a weight of 3 is picked three times as often as a weight of 1. */
    public record WeightedReward(int weight, Reward reward) {
    }
}
