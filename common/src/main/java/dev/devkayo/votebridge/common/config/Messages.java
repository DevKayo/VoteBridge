package dev.devkayo.votebridge.common.config;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import dev.devkayo.votebridge.common.Text;

/**
 * All player and admin facing text. {@code {prefix}} is an ordinary placeholder,
 * so a message without it is sent without prefix; an empty message is not sent.
 */
public record Messages(String prefix, Map<String, String> texts) {

    private static final Map<String, String> FALLBACK = fallback();

    public Messages {
        prefix = prefix == null ? "" : prefix;
        texts = Map.copyOf(texts);
    }

    public static Messages defaults() {
        return new Messages("&a[Vote] &f", FALLBACK);
    }

    /** The configured text, or the built-in default for keys missing from older configs. */
    public String raw(String key) {
        return texts.getOrDefault(key, FALLBACK.getOrDefault(key, ""));
    }

    /** Colour coded with placeholders filled in, or empty when the message is disabled. */
    public String render(String key, Map<String, String> values) {
        String text = raw(key);
        if (text.isEmpty()) {
            return "";
        }
        Map<String, String> all = new HashMap<>(values);
        all.put("prefix", prefix);
        return Text.render(text, all);
    }

    private static Map<String, String> fallback() {
        Map<String, String> texts = new LinkedHashMap<>();
        texts.put("links-header", "{prefix}&aVote for us and get rewards:");
        texts.put("links-entry", "&f- &b{link}");
        texts.put("links-empty", "{prefix}&eNo vote links are set up yet.");
        texts.put("thanks", "{prefix}&aThanks for voting, &f{player}&a!");
        texts.put("queued", "{prefix}&aYour vote was saved. You get the reward when you join.");
        texts.put("claimed", "{prefix}&aRewards handed out: &f{count}");
        texts.put("nothing-queued", "{prefix}&eNothing waiting for you.");
        texts.put("party-started", "{prefix}&6Vote party! Thanks for voting, everybody.");
        texts.put("no-permission", "{prefix}&cYou may not do that.");
        texts.put("console-only", "{prefix}&cThis only works from the console.");
        texts.put("player-not-found", "{prefix}&cThat does not look like a player name: &f{player}");
        texts.put("usage", "{prefix}&7/vb reload &8| &7test <player> [site] &8| &7votifier"
                + " &8| &7proxysecret");
        texts.put("reloaded", "{prefix}&aConfig reloaded.");
        texts.put("reload-failed", "{prefix}&cConfig not loaded, the log says why.");
        texts.put("test-sent", "{prefix}&aTest vote for &f{player} &aon &f{site}&a.");
        texts.put("votifier-header", "{prefix}&aVote intake:");
        texts.put("votifier-entry", "&7{label}: &f{value}");
        texts.put("votifier-label-mode", "Mode");
        texts.put("votifier-label-listening", "Listening");
        texts.put("votifier-label-key", "Public key");
        texts.put("votifier-label-token", "Token");
        texts.put("proxysecret-header", "{prefix}&aproxy.secret of this server:");
        texts.put("proxysecret", "&f{secret}");
        texts.put("proxysecret-hint", "&7Put this exact value into proxy.secret in"
                + " plugins/VoteBridge/config.yml on every backend server. It has to be"
                + " identical everywhere.");
        texts.put("proxysecret-missing", "{prefix}&cThere is no proxy.secret yet. The server log"
                + " says why.");
        return Map.copyOf(texts);
    }
}
