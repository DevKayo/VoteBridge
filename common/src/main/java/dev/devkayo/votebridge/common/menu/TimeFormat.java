package dev.devkayo.votebridge.common.menu;

import java.time.Duration;
import java.util.Map;
import dev.devkayo.votebridge.common.Text;

/** Durations as text, using the largest unit that is not zero. */
public record TimeFormat(String days, String hours, String minutes, String seconds) {

    public static TimeFormat defaults() {
        return new TimeFormat("{days}d {hours}h", "{hours}h {minutes}m", "{minutes}m", "{seconds}s");
    }

    public String format(Duration duration) {
        long total = Math.max(0L, duration.getSeconds());
        long d = total / 86_400;
        long h = total % 86_400 / 3_600;
        long m = total % 3_600 / 60;
        long s = total % 60;
        String template = d > 0 ? days : h > 0 ? hours : m > 0 ? minutes : seconds;
        return Text.fill(template, Map.of(
                "days", String.valueOf(d),
                "hours", String.valueOf(h),
                "minutes", String.valueOf(m),
                "seconds", String.valueOf(s)));
    }
}
