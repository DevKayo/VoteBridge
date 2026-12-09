package dev.devkayo.votebridge.common.votifier;

import java.util.concurrent.atomic.AtomicInteger;
import dev.devkayo.votebridge.common.OncePer;

/** Counts rejected connections of one kind and reports them at most once per interval. */
final class Rejections {

    private final OncePer gate;
    private final AtomicInteger count = new AtomicInteger();

    Rejections(long millis) {
        gate = new OncePer(millis);
    }

    /** Returns how many to report now, or 0 inside the interval. */
    int add(long now) {
        count.incrementAndGet();
        return gate.due(now) ? count.getAndSet(0) : 0;
    }
}
