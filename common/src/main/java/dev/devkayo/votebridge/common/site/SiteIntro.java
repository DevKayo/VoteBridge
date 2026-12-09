package dev.devkayo.votebridge.common.site;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.config.ConfigFile;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.SiteSettings;

/**
 * Checks the API key once at startup, logs which server it belongs to and
 * replaces the example vote link with the real one. Blocks on HTTP.
 */
public final class SiteIntro implements Runnable {

    /** Matches the slugs the site generates. */
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]([a-z0-9-]{0,70}[a-z0-9])?");

    private static final String SERVER_PATH = "/server/";
    private static final Pattern SAFE_PATH = Pattern.compile("(/[A-Za-z0-9._~-]+)*");
    private static final String VOTE_PATH = "/vote/";

    public interface Facts {
        SiteInfo info() throws IOException;
    }

    private final Platform platform;
    private final Facts facts;
    private final SiteSettings settings;
    private final Path configFile;
    private final Consumer<String> resolved;

    public SiteIntro(Platform platform, Facts facts, SiteSettings settings, Path configFile,
            Consumer<String> resolved) {
        this.platform = platform;
        this.facts = facts;
        this.settings = settings;
        this.configFile = configFile;
        this.resolved = resolved;
    }

    @Override
    public void run() {
        SiteInfo info;
        try {
            info = facts.info();
        } catch (SiteException rejected) {
            platform.warn(rejected.rejected()
                    ? settings.host() + " rejected the API key (" + rejected.getMessage() + "), so"
                            + " no votes are recovered through the site API. Copy site.key again"
                            + " from the server settings on " + settings.host()
                            + " and run /vb reload. Votifier votes keep working."
                    : settings.host() + " answered with an error: " + rejected.getMessage()
                            + ". Votes and rewards are not affected, polling retries by itself.");
            return;
        } catch (IOException | RuntimeException error) {
            platform.info("Could not ask " + settings.host() + " which server this key belongs to: "
                    + error.getMessage() + ". Votes and rewards are not affected, polling retries"
                    + " by itself.");
            return;
        }
        platform.info(greeting(info, settings.host()));

        String link = voteLink(info, settings);
        if (link.isEmpty()) {
            platform.info("The site answered without a usable server address, so the vote link in"
                    + " config.yml was left alone. Put your vote page under vote-links by hand.");
            return;
        }
        resolved.accept(link);
        fillIn(link);
    }

    static String greeting(SiteInfo info, String host) {
        String name = info.name().isBlank() ? "this server" : info.name();
        String rank = info.rank() == null ? "not ranked yet" : "rank " + info.rank() + " this week";
        return host + ": the API key belongs to " + name + ", " + rank + ", " + info.votesMonth()
                + " votes this month.";
    }

    // Empty if the site sent nothing usable.
    static String voteLink(SiteInfo info, SiteSettings settings) {
        String slug = slug(info);
        if (slug.isEmpty()) {
            return "";
        }
        int marker = info.url().lastIndexOf(SERVER_PATH);
        String base = marker < 0 ? "" : origin(info.url().substring(0, marker));
        return (base.isEmpty() ? settings.url() : base) + VOTE_PATH + slug;
    }

    // Only clean https URLs are kept, since the result is written to config.yml.
    private static String origin(String url) {
        try {
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null || !SAFE_PATH.matcher(uri.getRawPath()).matches()) {
                return "";
            }
            String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
            return "https://" + uri.getHost().toLowerCase(Locale.ROOT) + port + uri.getRawPath();
        } catch (URISyntaxException malformed) {
            return "";
        }
    }

    private static String slug(SiteInfo info) {
        String slug = info.slug().trim().toLowerCase(Locale.ROOT);
        if (slug.isEmpty()) {
            String url = info.url();
            int marker = url.lastIndexOf(SERVER_PATH);
            slug = marker < 0 ? "" : url.substring(marker + SERVER_PATH.length()).toLowerCase(Locale.ROOT);
        }
        return SLUG.matcher(slug).matches() ? slug : "";
    }

    private void fillIn(String link) {
        try {
            boolean[] replaced = {false};
            ConfigFile.rewrite(configFile, source -> {
                String edited = ConfigFile.replaceListEntry(
                        source, "vote-links", PluginConfig::isPlaceholderVoteLink, link);
                replaced[0] = !edited.equals(source);
                return edited;
            });
            if (replaced[0]) {
                platform.info("vote-links in " + configFile + " still had the example link, so it"
                        + " was filled in with " + link + ".");
            }
        } catch (IOException | RuntimeException error) {
            platform.info("vote-links in " + configFile + " could not be filled in with " + link
                    + ": " + error.getMessage() + ". /vote shows the right link anyway.");
        }
    }
}
