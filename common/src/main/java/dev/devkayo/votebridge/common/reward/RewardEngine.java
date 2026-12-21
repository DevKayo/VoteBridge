package dev.devkayo.votebridge.common.reward;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.random.RandomGenerator;
import dev.devkayo.votebridge.common.Text;
import dev.devkayo.votebridge.common.config.Reward;

public final class RewardEngine {

    /** Extras may carry extras of their own; this stops a config from nesting them without end. */
    private static final int MAX_DEPTH = 3;

    private final Dispatcher dispatcher;
    private final RandomGenerator random;

    public RewardEngine(Dispatcher dispatcher) {
        this(dispatcher, new Random());
    }

    public RewardEngine(Dispatcher dispatcher, RandomGenerator random) {
        this.dispatcher = dispatcher;
        this.random = random;
    }

    public void give(String player, String site, Reward reward, Map<String, String> values, String prefix) {
        give(player, site, reward, values, prefix, true);
    }

    /**
     * @param broadcast false drops the broadcast lines, for example while a player's broadcast cooldown runs
     * @return whether something was broadcast
     */
    public boolean give(String player, String site, Reward reward, Map<String, String> values, String prefix,
            boolean broadcast) {
        boolean announced = false;
        for (Reward payout : roll(reward)) {
            RewardAction action = build(player, site, payout, values, prefix);
            if (!broadcast) {
                action = new RewardAction(action.player(), action.site(), action.commands(), action.message(), "",
                        action.sound(), action.title(), action.subtitle(), action.actionbar());
            }
            if (!action.isEmpty()) {
                dispatcher.dispatch(action);
                announced |= !action.broadcast().isEmpty();
            }
        }
        return announced;
    }

    /** The reward itself, followed by the chance extras that hit and the pick from the random pool. */
    List<Reward> roll(Reward reward) {
        List<Reward> payouts = new ArrayList<>();
        roll(reward, payouts, 0);
        return payouts;
    }

    private void roll(Reward reward, List<Reward> payouts, int depth) {
        payouts.add(reward);
        if (depth >= MAX_DEPTH) {
            return;
        }
        for (Reward.ChanceReward extra : reward.chance()) {
            if (random.nextDouble() < extra.chance()) {
                roll(extra.reward(), payouts, depth + 1);
            }
        }
        int total = reward.random().stream().mapToInt(Reward.WeightedReward::weight).sum();
        if (total <= 0) {
            return;
        }
        int pick = random.nextInt(total);
        for (Reward.WeightedReward entry : reward.random()) {
            pick -= entry.weight();
            if (pick < 0) {
                roll(entry.reward(), payouts, depth + 1);
                return;
            }
        }
    }

    public static RewardAction build(String player, String site, Reward reward,
            Map<String, String> values, String prefix) {
        List<String> commands = new ArrayList<>(reward.commands().size());
        for (String command : reward.commands()) {
            String filled = Text.fill(command, values).trim();
            if (!filled.isEmpty()) {
                commands.add(filled);
            }
        }
        Map<String, String> all = new HashMap<>(values);
        all.put("prefix", prefix);
        return new RewardAction(
                player,
                site,
                commands,
                line(reward.message(), all),
                line(reward.broadcast(), all),
                reward.sound().trim(),
                line(reward.title(), all),
                line(reward.subtitle(), all),
                line(reward.actionbar(), all));
    }

    private static String line(String template, Map<String, String> values) {
        return template.isEmpty() ? "" : Text.render(template, values);
    }
}
