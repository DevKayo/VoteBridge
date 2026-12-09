package dev.devkayo.votebridge.common.proxy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Arrays;
import dev.devkayo.votebridge.common.store.NetworkCount;

/**
 * HMAC-signed vote sent from the proxy to a backend, with the numbers the proxy
 * gave it. Clients can send on the same channel, so it carries no commands; the
 * nonce lets the backend drop replays.
 *
 * <p>The first byte tells the kinds apart: a vote, a {@link ProxySyncMessage}
 * or an ack, each in the layout of this version or of 1.1 and older. Old
 * layouts are recognised, so a proxy and a backend on different versions can
 * say so in the log instead of failing quietly.
 */
public record ProxyVoteMessage(String player, String site, long castAt, long sentAt, long nonce,
        NetworkCount count) {

    public static final String CHANNEL = "votebridge:votes";

    static final byte OLD_VOTE = 1;
    static final byte OLD_ACK = 2;
    static final byte VOTE = 3;
    static final byte SYNC = 4;
    static final byte ACK = 5;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long MAX_AGE_MILLIS = 60_000L;

    public ProxyVoteMessage(String player, String site, long castAt, long sentAt, NetworkCount count) {
        this(player, site, castAt, sentAt, RANDOM.nextLong(), count);
    }

    public byte[] encode(String secret) {
        try {
            byte[] body = body();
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

    public enum Rejected {
        MALFORMED,
        EXPIRED,
        /** Well formed, but signed with another secret. */
        SIGNATURE,
        /** Signed with the right secret by a proxy on VoteBridge 1.1 or older. */
        OLD_VERSION
    }

    /** Exactly one of the two is set. */
    public record Checked(ProxyVoteMessage message, Rejected rejected) {
    }

    /** What kind of message {@code data} claims to be, judged by its first byte only. */
    public static boolean isSync(byte[] data) {
        return data != null && data.length > 0 && data[0] == SYNC;
    }

    /** Returns null when the message is malformed, too old or not signed with {@code secret}. */
    public static ProxyVoteMessage decode(byte[] data, String secret, long now) {
        return check(data, secret, now).message();
    }

    /** Like {@link #decode}, but also returns the reason for a rejection. */
    public static Checked check(byte[] data, String secret, long now) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            byte kind = in.readByte();
            if (kind == OLD_VOTE) {
                return checkOld(in, secret);
            }
            if (kind != VOTE) {
                return rejected(Rejected.MALFORMED);
            }
            String player = in.readUTF();
            String site = in.readUTF();
            long castAt = in.readLong();
            long sentAt = in.readLong();
            long nonce = in.readLong();
            int total = in.readInt();
            int month = in.readInt();
            int streak = in.readInt();
            boolean streakGrew = in.readBoolean();
            NetworkCount count = new NetworkCount(total, month, streak, streakGrew, in.readLong());
            byte[] signature = new byte[in.readUnsignedShort()];
            in.readFully(signature);

            ProxyVoteMessage message = new ProxyVoteMessage(player, site, castAt, sentAt, nonce, count);
            if (!Signer.valid(message.body(), signature, secret)) {
                return rejected(Rejected.SIGNATURE);
            }
            if (Math.abs(now - sentAt) > MAX_AGE_MILLIS) {
                return rejected(Rejected.EXPIRED);
            }
            return new Checked(message, null);
        } catch (IOException malformed) {
            return rejected(Rejected.MALFORMED);
        }
    }

    // The 1.1 layout: player, site, castAt, sentAt, nonce. Only a valid signature counts as an old proxy.
    private static Checked checkOld(DataInputStream in, String secret) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream body = new DataOutputStream(buffer);
        body.writeByte(OLD_VOTE);
        body.writeUTF(in.readUTF());
        body.writeUTF(in.readUTF());
        body.writeLong(in.readLong());
        body.writeLong(in.readLong());
        body.writeLong(in.readLong());
        byte[] signature = new byte[in.readUnsignedShort()];
        in.readFully(signature);
        return rejected(Signer.valid(buffer.toByteArray(), signature, secret) ? Rejected.OLD_VERSION
                : Rejected.SIGNATURE);
    }

    private static Checked rejected(Rejected reason) {
        return new Checked(null, reason);
    }

    private byte[] body() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        out.writeByte(VOTE);
        out.writeUTF(player);
        out.writeUTF(site);
        out.writeLong(castAt);
        out.writeLong(sentAt);
        out.writeLong(nonce);
        out.writeInt(count.total());
        out.writeInt(count.month());
        out.writeInt(count.streak());
        out.writeBoolean(count.streakGrew());
        out.writeLong(count.sequence());
        return buffer.toByteArray();
    }

    /**
     * The signed ack a backend sends back for a verified vote. {@code total} and
     * {@code month} are the backend's own counts after the vote, -1 for a repeat;
     * the proxy raises its counts to them.
     */
    public byte[] acknowledgement(String secret, int total, int month) {
        byte[] body = ackBody(nonce, total, month);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        buffer.writeBytes(body);
        buffer.writeBytes(Signer.sign(body, secret));
        return buffer.toByteArray();
    }

    /** A verified ack: {@code oldVersion} when it came from a backend on 1.1 or older. */
    public record Ack(long nonce, int total, int month, boolean oldVersion) {
    }

    /** The ack in {@code data}, or null if it is not an ack signed with {@code secret}. */
    public static Ack acknowledged(byte[] data, String secret) {
        if (data == null || data.length == 0) {
            return null;
        }
        if (data[0] == OLD_ACK) {
            int bodyLength = 1 + Long.BYTES;
            if (data.length <= bodyLength) {
                return null;
            }
            long nonce = ByteBuffer.wrap(data, 1, Long.BYTES).getLong();
            byte[] body = ByteBuffer.allocate(bodyLength).put(OLD_ACK).putLong(nonce).array();
            byte[] signature = Arrays.copyOfRange(data, bodyLength, data.length);
            return Signer.valid(body, signature, secret) ? new Ack(nonce, -1, -1, true) : null;
        }
        int bodyLength = 1 + Long.BYTES + 2 * Integer.BYTES;
        if (data[0] != ACK || data.length <= bodyLength) {
            return null;
        }
        ByteBuffer read = ByteBuffer.wrap(data, 1, bodyLength - 1);
        long nonce = read.getLong();
        int total = read.getInt();
        int month = read.getInt();
        byte[] signature = Arrays.copyOfRange(data, bodyLength, data.length);
        return Signer.valid(ackBody(nonce, total, month), signature, secret) ? new Ack(nonce, total, month, false)
                : null;
    }

    private static byte[] ackBody(long nonce, int total, int month) {
        return ByteBuffer.allocate(1 + Long.BYTES + 2 * Integer.BYTES).put(ACK).putLong(nonce).putInt(total)
                .putInt(month).array();
    }
}
