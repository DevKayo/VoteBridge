package dev.devkayo.votebridge.common;

import java.util.ArrayList;
import java.util.List;
import dev.devkayo.votebridge.common.config.ExecuteMode;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.proxy.ProxySecret;

/** The summary logged once at startup. */
public final class Startup {

    private Startup() {
    }

    /** @param role a line from {@link #serverRole} or {@link #proxyRole} */
    public static List<String> lines(String version, PluginConfig config, String intake, String role) {
        List<String> lines = new ArrayList<>(4);
        lines.add("VoteBridge " + version + " is up. Vote intake: " + intake);
        lines.add(role);
        lines.add(site(config));
        lines.add(setup(config));
        return lines;
    }

    public static String serverRole(String channel, String secret) {
        if (ProxySecret.usable(secret)) {
            return "Role: single server, and ready as a backend: forwarded votes are accepted on"
                    + " channel " + channel + " as soon as proxy.secret here is the same value as"
                    + " on the proxy. The first forwarded vote that arrives says so in this log.";
        }
        return "Role: single server. Forwarded votes are NOT accepted: proxy.secret is empty, so"
                + " nothing arriving on channel " + channel + " can be checked.";
    }

    public static String proxyRole(ExecuteMode execute, String channel, String secret) {
        if (execute != ExecuteMode.SERVER) {
            return "Role: proxy, running the rewards itself (execute: PROXY). Nothing is forwarded"
                    + " to the backend servers.";
        }
        if (ProxySecret.usable(secret)) {
            return "Role: proxy, counting every vote and forwarding it to the backend server the player"
                    + " is on (execute: SERVER) over channel " + channel + ". Every backend needs the"
                    + " same proxy.secret (read it with /vb proxysecret) and the same VoteBridge version."
                    + " /vote is left to the backends, so players get the vote menu there.";
        }
        return "Role: proxy, but nothing is forwarded, because proxy.secret is empty. See the"
                + " warning above.";
    }

    private static String site(PluginConfig config) {
        if (config.site().usable()) {
            return "Site API: on, asking " + config.site().host() + " every "
                    + config.site().pollSeconds() + " seconds for votes cast while this server was"
                    + " down.";
        }
        if (config.site().enabled()) {
            return "Site API: off, because site.key in config.yml is empty. Copy the key from the"
                    + " server settings on " + config.site().host() + ".";
        }
        return "Site API: off. Set site.enabled to true and paste your site.key to recover votes"
                + " cast while this server was down.";
    }

    private static String setup(PluginConfig config) {
        int sites = config.siteRewards().size();
        return "Rewards: the default plus " + sites + " vote site" + (sites == 1 ? "" : "s")
                + ", milestones " + onOff(config.milestones().enabled())
                + ", vote party " + onOff(config.voteParty().enabled())
                + ", " + config.voteLinks().size() + " vote link"
                + (config.voteLinks().size() == 1 ? "" : "s")
                + (config.debug() ? ", debug on." : ".");
    }

    private static String onOff(boolean enabled) {
        return enabled ? "on" : "off";
    }
}
