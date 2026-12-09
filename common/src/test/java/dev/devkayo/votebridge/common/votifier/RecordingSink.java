package dev.devkayo.votebridge.common.votifier;

import java.time.Instant;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import dev.devkayo.votebridge.common.VoteSink;

final class RecordingSink implements VoteSink {

    private final BlockingQueue<String> votes = new ArrayBlockingQueue<>(8);

    @Override
    public void accept(String player, String site, boolean fromVotifier, Instant castAt) {
        votes.offer(player + "@" + site + (fromVotifier ? "/votifier" : "/api"));
    }

    @Override
    public int claim(String player) {
        return 0;
    }

    String awaitVote(long millis) throws InterruptedException {
        return votes.poll(millis, TimeUnit.MILLISECONDS);
    }

    boolean empty() {
        return votes.isEmpty();
    }
}
