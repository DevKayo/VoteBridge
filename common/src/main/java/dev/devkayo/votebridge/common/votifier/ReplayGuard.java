package dev.devkayo.votebridge.common.votifier;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Remembers recent v1 blocks, which carry no challenge and could otherwise be replayed. */
final class ReplayGuard {

    private final long keepMillis;
    private final int capacity;
    private final Map<ByteBuffer, Long> seen;

    ReplayGuard(long keepMillis, int capacity) {
        this.keepMillis = keepMillis;
        this.capacity = capacity;
        this.seen = new LinkedHashMap<>(16, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<ByteBuffer, Long> eldest) {
                return size() > ReplayGuard.this.capacity;
            }
        };
    }

    synchronized boolean firstSeen(byte[] block, long now) {
        Iterator<Long> oldest = seen.values().iterator();
        while (oldest.hasNext() && now - oldest.next() >= keepMillis) {
            oldest.remove();
        }
        ByteBuffer key = ByteBuffer.wrap(sha256(block));
        if (seen.containsKey(key)) {
            return false;
        }
        seen.put(key, now);
        return true;
    }

    synchronized int size() {
        return seen.size();
    }

    private static byte[] sha256(byte[] block) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(block);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("every Java runtime ships SHA-256", impossible);
        }
    }
}
