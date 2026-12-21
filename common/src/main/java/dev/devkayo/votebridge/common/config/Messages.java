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
        return new Messages("&#ABFF64&lVOTE &7▷ &7", FALLBACK);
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
        texts.put("links-header", "{prefix}Vote for us and get rewards:");
        texts.put("links-entry", " &#ABFF64▶ &#ABFF64{link}");
        texts.put("links-hover", "&#ABFF64Click to open the vote page");
        texts.put("links-empty", "{prefix}No vote links are set up yet.");
        texts.put("thanks", "{prefix}Thanks for voting, &f{player}&7!");
        texts.put("queued", "{prefix}Your vote was saved. You get the reward when you join.");
        texts.put("claimed", "{prefix}Rewards handed out: &#ABFF64{count}");
        texts.put("claim-later", "{prefix}Your rewards are safe, but cannot be handed out right now. Try again later.");
        texts.put("nothing-queued", "{prefix}Nothing waiting for you.");
        texts.put("party-started", "{prefix}&#FCD05C&lVOTE PARTY! &7Thanks for voting, everybody.");
        texts.put("no-permission", "{prefix}&#FF0072You may not do that.");
        texts.put("players-only", "{prefix}&#FF0072Only players can do that.");
        texts.put("console-only", "{prefix}&#FF0072This only works from the console.");
        texts.put("player-not-found", "{prefix}&#FF0072That does not look like a player name: &f{player}");
        texts.put("usage", "{prefix}&f/vb &7opens the admin menu &7| &f/vb reload &7| &f/vb test <player> [site] &7| &f/vb votifier"
                + " &7| &f/vb proxysecret");
        texts.put("help-header", "{prefix}VoteBridge commands:");
        texts.put("help-entry", " &7• &f{command}&7: {description}");
        texts.put("status-header", "{prefix}VoteBridge on this proxy:");
        texts.put("status-entry", " &7• &7{label}: &f{value}");
        texts.put("reloaded", "{prefix}Config reloaded.");
        texts.put("reload-failed", "{prefix}&#FF0072Config not loaded, the log says why.");
        texts.put("menu-reload-failed", "{prefix}&#FF0072Config reloaded, but menu.yml was not. The log says"
                + " why.");
        texts.put("test-sent", "{prefix}Test vote for &f{player} &7on &#ABFF64{site}&7.");
        texts.put("votifier-header", "{prefix}Vote intake:");
        texts.put("votifier-entry", " &7• &7{label}: &f{value}");
        texts.put("votifier-label-mode", "Mode");
        texts.put("votifier-label-listening", "Listening");
        texts.put("votifier-label-key", "Public key");
        texts.put("votifier-label-token", "Token");
        texts.put("proxysecret-header", "{prefix}proxy.secret of this server:");
        texts.put("proxysecret", "&f{secret}");
        texts.put("proxysecret-hint", "&7Put this exact value into proxy.secret in"
                + " plugins/VoteBridge/config.yml on every backend server. It has to be"
                + " identical everywhere.");
        texts.put("proxysecret-missing", "{prefix}&#FF0072There is no proxy.secret yet. The server log"
                + " says why.");
        return Map.copyOf(texts);
    }
}
