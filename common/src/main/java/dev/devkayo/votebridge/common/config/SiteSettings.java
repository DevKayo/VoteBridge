package dev.devkayo.votebridge.common.config;

import java.util.Locale;

public record SiteSettings(boolean enabled, String url, String key, int pollSeconds) {

    /** The API rate limits plugin reads. */
    public static final int MIN_POLL_SECONDS = 60;

    public SiteSettings {
        url = url == null ? "" : stripTrailingSlash(url.trim());
        key = key == null ? "" : key.trim();
        pollSeconds = Math.max(MIN_POLL_SECONDS, pollSeconds);
    }

    public static SiteSettings disabled() {
        return new SiteSettings(false, "https://minecraftvote.net", "", 300);
    }

    public boolean usable() {
        return enabled && !url.isEmpty() && !key.isEmpty();
    }

    /** Host of {@link #url}, also the service name the site sends over Votifier. */
    public String host() {
        String withoutScheme = url.replaceFirst("^[a-zA-Z]+://", "");
        int slash = withoutScheme.indexOf('/');
        String host = slash < 0 ? withoutScheme : withoutScheme.substring(0, slash);
        int colon = host.indexOf(':');
        return (colon < 0 ? host : host.substring(0, colon)).toLowerCase(Locale.ROOT);
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    @Override
    public String toString() {
        return "SiteSettings[enabled=" + enabled + ", url=" + url + ", key=" + (key.isEmpty() ? "unset" : "set")
                + ", pollSeconds=" + pollSeconds + "]";
    }
}
