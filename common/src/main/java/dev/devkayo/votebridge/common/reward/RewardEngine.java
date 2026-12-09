package dev.devkayo.votebridge.common.reward;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.Text;
import dev.devkayo.votebridge.common.config.Reward;

public final class RewardEngine {

    private final Dispatcher dispatcher;

    public RewardEngine(Dispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    public void give(String player, String site, Reward reward, Map<String, String> values, String prefix) {
        RewardAction action = build(player, site, reward, values, prefix);
        if (action.commands().isEmpty() && action.message().isEmpty() && action.broadcast().isEmpty()) {
            return;
        }
        dispatcher.dispatch(action);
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
                reward.sound().trim());
    }

    private static String line(String template, Map<String, String> values) {
        return template.isEmpty() ? "" : Text.render(template, values);
    }
}
