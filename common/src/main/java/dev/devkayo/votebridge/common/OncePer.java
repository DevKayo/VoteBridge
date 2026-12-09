package dev.devkayo.votebridge.common;

/** Rate limit for log lines that can be triggered from outside. */
public final class OncePer {

    private final long millis;

    private boolean fired;
    private long last;

    public OncePer(long millis) {
        this.millis = millis;
    }

    /** True at most once per interval; {@code now} is a wall clock in milliseconds. */
    public synchronized boolean due(long now) {
        if (fired && now - last < millis) {
            return false;
        }
        fired = true;
        last = now;
        return true;
    }
}
