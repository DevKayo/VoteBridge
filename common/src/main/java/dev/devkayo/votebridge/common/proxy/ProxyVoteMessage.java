package dev.devkayo.votebridge.common.proxy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * HMAC-signed vote sent from the proxy to a backend. Clients can send on the same
 * channel, so it carries no commands; the nonce lets the backend drop replays.
 */
public record ProxyVoteMessage(String player, String site, long castAt, long sentAt, long nonce) {

    public static final String CHANNEL = "votebridge:votes";

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final byte VERSION = 1;
    /** Distinct from {@link #VERSION}, so a vote reflected back to the proxy cannot pass as an ack. */
    private static final byte ACK = 2;
    private static final String ALGORITHM = "HmacSHA256";
    private static final long MAX_AGE_MILLIS = 60_000L;

    public ProxyVoteMessage(String player, String site, long castAt, long sentAt) {
        this(player, site, castAt, sentAt, RANDOM.nextLong());
    }

    public byte[] encode(String secret) {
        try {
            byte[] body = body();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(buffer);
            out.write(body);
            byte[] signature = sign(body, secret);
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
        SIGNATURE
    }

    /** Exactly one of the two is set. */
    public record Checked(ProxyVoteMessage message, Rejected rejected) {
    }

    /** Returns null when the message is malformed, too old or not signed with {@code secret}. */
    public static ProxyVoteMessage decode(byte[] data, String secret, long now) {
        return check(data, secret, now).message();
    }

    /** Like {@link #decode}, but also returns the reason for a rejection. */
    public static Checked check(byte[] data, String secret, long now) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            if (in.readByte() != VERSION) {
                return rejected(Rejected.MALFORMED);
            }
            String player = in.readUTF();
            String site = in.readUTF();
            long castAt = in.readLong();
            long sentAt = in.readLong();
            long nonce = in.readLong();
            byte[] signature = new byte[in.readUnsignedShort()];
            in.readFully(signature);

            ProxyVoteMessage message = new ProxyVoteMessage(player, site, castAt, sentAt, nonce);
            if (!MessageDigest.isEqual(signature, sign(message.body(), secret))) {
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

    private static Checked rejected(Rejected reason) {
        return new Checked(null, reason);
    }

    private byte[] body() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        out.writeByte(VERSION);
        out.writeUTF(player);
        out.writeUTF(site);
        out.writeLong(castAt);
        out.writeLong(sentAt);
        out.writeLong(nonce);
        return buffer.toByteArray();
    }

    private static byte[] sign(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return mac.doFinal(body);
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("HmacSHA256 is not available", error);
        }
    }

    /** The signed ack a backend sends back for a verified vote. */
    public byte[] acknowledgement(String secret) {
        byte[] body = ackBody(nonce);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        buffer.writeBytes(body);
        buffer.writeBytes(sign(body, secret));
        return buffer.toByteArray();
    }

    /** The nonce {@code data} acknowledges, or null if it is not an ack signed with {@code secret}. */
    public static Long acknowledged(byte[] data, String secret) {
        int bodyLength = 1 + Long.BYTES;
        if (data == null || data.length <= bodyLength || data[0] != ACK) {
            return null;
        }
        long nonce = ByteBuffer.wrap(data, 1, Long.BYTES).getLong();
        byte[] signature = Arrays.copyOfRange(data, bodyLength, data.length);
        return MessageDigest.isEqual(signature, sign(ackBody(nonce), secret)) ? nonce : null;
    }

    private static byte[] ackBody(long nonce) {
        return ByteBuffer.allocate(1 + Long.BYTES).put(ACK).putLong(nonce).array();
    }
}
