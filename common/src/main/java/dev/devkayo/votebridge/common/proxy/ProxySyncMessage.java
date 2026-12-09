package dev.devkayo.votebridge.common.proxy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.store.NetworkSync;
import dev.devkayo.votebridge.common.store.TopVoter;

/**
 * Signed copy of a player's network-wide numbers, sent by the proxy whenever
 * the player joins a backend, so the vote menu and the placeholders there
 * show the same values on every server.
 */
public final class ProxySyncMessage {

    private static final long MAX_AGE_MILLIS = 60_000L;
    private static final int MAX_SITES = 64;
    private static final int MAX_TOP = 10;

    private ProxySyncMessage() {
    }

    public static byte[] encode(NetworkSync sync, long sentAt, String secret) {
        try {
            byte[] body = body(sync, sentAt);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(buffer);
            out.write(body);
            byte[] signature = Signer.sign(body, secret);
            out.writeShort(signature.length);
            out.write(signature);
            return buffer.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** The sync in {@code data}, or null when it is malformed, too old or not signed with {@code secret}. */
    public static NetworkSync decode(byte[] data, String secret, long now) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            if (in.readByte() != ProxyVoteMessage.SYNC) {
                return null;
            }
            String player = in.readUTF();
            long sentAt = in.readLong();
            int total = in.readInt();
            int month = in.readInt();
            int streak = in.readInt();
            long streakDay = in.readLong();
            long lastVote = in.readLong();
            long sequence = in.readLong();
            int siteCount = in.readUnsignedShort();
            if (siteCount > MAX_SITES) {
                return null;
            }
            Map<String, Long> sites = new LinkedHashMap<>();
            for (int index = 0; index < siteCount; index++) {
                sites.put(in.readUTF(), in.readLong());
            }
            int topCount = in.readUnsignedShort();
            if (topCount > MAX_TOP) {
                return null;
            }
            List<TopVoter> top = new ArrayList<>();
            for (int index = 0; index < topCount; index++) {
                top.add(new TopVoter(in.readUTF(), in.readInt()));
            }
            byte[] signature = new byte[in.readUnsignedShort()];
            in.readFully(signature);

            NetworkSync sync = new NetworkSync(player, total, month, streak, streakDay, lastVote, sites, sequence, top);
            if (!Signer.valid(body(sync, sentAt), signature, secret) || Math.abs(now - sentAt) > MAX_AGE_MILLIS) {
                return null;
            }
            return sync;
        } catch (IOException | RuntimeException malformed) {
            return null;
        }
    }

    private static byte[] body(NetworkSync sync, long sentAt) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        out.writeByte(ProxyVoteMessage.SYNC);
        out.writeUTF(sync.player());
        out.writeLong(sentAt);
        out.writeInt(sync.total());
        out.writeInt(sync.month());
        out.writeInt(sync.streak());
        out.writeLong(sync.streakDay());
        out.writeLong(sync.lastVote());
        out.writeLong(sync.sequence());
        List<Map.Entry<String, Long>> sites = new ArrayList<>(sync.sites().entrySet());
        sites.sort(Map.Entry.comparingByKey());
        int siteCount = Math.min(MAX_SITES, sites.size());
        out.writeShort(siteCount);
        for (Map.Entry<String, Long> site : sites.subList(0, siteCount)) {
            out.writeUTF(site.getKey());
            out.writeLong(site.getValue());
        }
        int topCount = Math.min(MAX_TOP, sync.top().size());
        out.writeShort(topCount);
        for (TopVoter voter : sync.top().subList(0, topCount)) {
            out.writeUTF(voter.name());
            out.writeInt(voter.votes());
        }
        return buffer.toByteArray();
    }
}
