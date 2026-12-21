package dev.devkayo.votebridge.common.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The whole config.yml, immutable and already validated. */
public record PluginConfig(
        SiteSettings site,
        List<String> voteLinks,
        ExecuteMode execute,
        String proxySecret,
        Messages messages,
        Reward defaultReward,
        Map<String, Reward> siteRewards,
        Milestones milestones,
        VoteParty voteParty,
        OfflineSettings offline,
        VotifierSettings votifier,
        boolean debug,
        Map<String, Reward> permissionBonus,
        Streaks streaks,
        Reminder reminder,
        Broadcasts broadcasts) {

    /** The shipped example link, replaced once the site API provides the real one. */
    public static final String PLACEHOLDER_VOTE_LINK = "/vote/your-server";

    private static final PluginConfig FALLBACK = buildFallback();

    public PluginConfig {
        voteLinks = List.copyOf(voteLinks);
        siteRewards = Map.copyOf(siteRewards);
        permissionBonus = Collections.unmodifiableMap(new LinkedHashMap<>(permissionBonus));
        proxySecret = proxySecret == null ? "" : proxySecret.trim();
    }

    /**
     * Used when config.yml cannot be read. Vote intake is off, otherwise an empty
     * token would be regenerated and written over the real one in the file.
     */
    public static PluginConfig fallback() {
        return FALLBACK;
    }

    /** True while config.yml could not be read, so nobody knows which rewards to pay. */
    public boolean isFallback() {
        return this == FALLBACK;
    }

    private static PluginConfig buildFallback() {
        PluginConfig defaults = defaults();
        return new PluginConfig(defaults.site, defaults.voteLinks, defaults.execute, defaults.proxySecret,
                defaults.messages, defaults.defaultReward, defaults.siteRewards, defaults.milestones,
                defaults.voteParty, defaults.offline,
                new VotifierSettings(VotifierMode.OFF, "0.0.0.0", VotifierSettings.DEFAULT_PORT, ""),
                defaults.debug, defaults.permissionBonus, defaults.streaks, defaults.reminder, defaults.broadcasts);
    }

    public static PluginConfig defaults() {
        return new PluginConfig(
                SiteSettings.disabled(),
                List.of(),
                ExecuteMode.SERVER,
                "",
                Messages.defaults(),
                Reward.NONE,
                Map.of(),
                Milestones.disabled(),
                VoteParty.disabled(),
                OfflineSettings.defaults(),
                VotifierSettings.defaults(),
                false,
                Map.of(),
                Streaks.disabled(),
                Reminder.disabled(),
                Broadcasts.defaults());
    }

    public static boolean isPlaceholderVoteLink(String link) {
        return link != null && link.trim().endsWith(PLACEHOLDER_VOTE_LINK);
    }

    /** The links {@code /vote} shows, without the example link. */
    public List<String> shownVoteLinks() {
        return voteLinks.stream().filter(link -> !isPlaceholderVoteLink(link)).toList();
    }

    public PluginConfig withProxySecret(String secret) {
        return new PluginConfig(site, voteLinks, execute, secret, messages, defaultReward, siteRewards,
                milestones, voteParty, offline, votifier, debug, permissionBonus, streaks, reminder, broadcasts);
    }

    /** Same config with the example vote link replaced, or {@code this} if there is none. */
    public PluginConfig withVoteLink(String link) {
        List<String> replaced = new ArrayList<>(voteLinks.size());
        boolean done = false;
        for (String existing : voteLinks) {
            if (!done && isPlaceholderVoteLink(existing)) {
                replaced.add(link);
                done = true;
            } else {
                replaced.add(existing);
            }
        }
        if (!done) {
            return this;
        }
        return new PluginConfig(site, replaced, execute, proxySecret, messages, defaultReward,
                siteRewards, milestones, voteParty, offline, votifier, debug, permissionBonus, streaks, reminder,
                broadcasts);
    }

    public Reward rewardFor(String siteName) {
        if (siteName != null) {
            Reward override = siteRewards.get(siteName.toLowerCase(Locale.ROOT));
            if (override != null) {
                return override;
            }
        }
        return defaultReward;
    }
}
