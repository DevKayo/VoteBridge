package dev.devkayo.votebridge.common.votifier;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import dev.devkayo.votebridge.common.Debug;
import dev.devkayo.votebridge.common.OncePer;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.VoteInput;
import dev.devkayo.votebridge.common.VoteSink;
import dev.devkayo.votebridge.common.config.VotifierSettings;

/**
 * Standalone Votifier listener for protocol v1 (RSA block) and v2 (signed JSON).
 * The first two bytes a client sends decide the version; v1 clients ignore the greeting.
 */
public final class VotifierServer implements AutoCloseable {

    /** Total time a connection may stay open, so a slow client cannot hold a worker. */
    public static final int DEFAULT_DEADLINE_MILLIS = 5_000;

    /** Open connections per address; a busy vote site may deliver several votes at once. */
    static final int PER_REMOTE = 4;

    /** {@code s:} */
    private static final byte[] V2_MAGIC = {0x73, 0x3A};

    private static final String OK = "{\"status\":\"ok\"}";
    private static final String HMAC = "HmacSHA256";
    private static final String V1_CIPHER = "RSA/ECB/PKCS1Padding";
    private static final String V1_OPCODE = "VOTE";
    private static final int V1_MIN_PARTS = 4;

    private static final int MAX_V2_FRAME = 8192;
    private static final int MAX_V1_BLOCK = 1024;
    private static final int BACKLOG = 64;
    /** The version bytes come at once from a real client, so a silent one gives its worker back early. */
    private static final int HEAD_MILLIS = 2_000;
    private static final int MAX_CONNECTIONS = 128;
    private static final int WAITING_CONNECTIONS = 32;
    private static final long IDLE_SECONDS = 30L;
    private static final long SUMMARY_MILLIS = 60_000L;
    private static final long ACCEPT_BACKOFF_MILLIS = 50L;
    private static final long REPLAY_MILLIS = TimeUnit.HOURS.toMillis(24);
    private static final int REPLAY_CAPACITY = 10_000;

    /** The per address limit counts IPv6 clients by their /64 prefix. */
    private static final int IPV6_PREFIX_BYTES = 8;

    /** 24 base64 characters. */
    private static final int CHALLENGE_BYTES = 18;

    private final Platform platform;
    private final String host;
    private final int port;
    private final String token;
    private final VotifierKeys keys;
    private final Supplier<VoteSink> sink;
    private final int deadlineMillis;
    private final int perRemote;
    private final boolean debug;
    private final SecureRandom random = new SecureRandom();
    private final Map<Object, Integer> open = new HashMap<>();
    private final ReplayGuard replays;
    /** Votes the site was told are fine, but the main thread has not taken yet. */
    private final Queue<Runnable> handedOver = new ConcurrentLinkedQueue<>();
    private final Rejections busy = new Rejections(SUMMARY_MILLIS);
    private final Rejections undecryptable = new Rejections(SUMMARY_MILLIS);
    private final Rejections notAVote = new Rejections(SUMMARY_MILLIS);
    private final Rejections replayed = new Rejections(SUMMARY_MILLIS);
    private final OncePer acceptFailed = new OncePer(SUMMARY_MILLIS);
    private final OncePer connectionFailed = new OncePer(SUMMARY_MILLIS);

    private volatile boolean closed;
    private ServerSocket server;
    private ThreadPoolExecutor workers;

    public VotifierServer(Platform platform, String host, int port, String token, VotifierKeys keys,
            Supplier<VoteSink> sink, int deadlineMillis, boolean debug) {
        this(platform, host, port, token, keys, sink, deadlineMillis, PER_REMOTE, debug);
    }

    VotifierServer(Platform platform, String host, int port, String token, VotifierKeys keys,
            Supplier<VoteSink> sink, int deadlineMillis, int perRemote, boolean debug) {
        this(platform, host, port, token, keys, sink, deadlineMillis, perRemote, debug, replayGuard());
    }

    private VotifierServer(Platform platform, String host, int port, String token, VotifierKeys keys,
            Supplier<VoteSink> sink, int deadlineMillis, int perRemote, boolean debug, ReplayGuard replays) {
        this.replays = replays;
        this.platform = platform;
        this.host = host;
        this.port = port;
        this.token = token == null ? "" : token;
        this.keys = keys;
        this.sink = sink;
        this.deadlineMillis = deadlineMillis;
        this.perRemote = perRemote;
        this.debug = debug;
    }

    public static VotifierServer of(Platform platform, VotifierSettings settings, VotifierKeys keys,
            Supplier<VoteSink> sink, boolean debug) {
        return of(platform, settings, keys, sink, debug, replayGuard());
    }

    /** With a guard that outlives this listener, so a restart does not let old v1 blocks in again. */
    static VotifierServer of(Platform platform, VotifierSettings settings, VotifierKeys keys,
            Supplier<VoteSink> sink, boolean debug, ReplayGuard replays) {
        return new VotifierServer(platform, settings.host(), settings.port(), settings.token(), keys, sink,
                DEFAULT_DEADLINE_MILLIS, PER_REMOTE, debug, replays);
    }

    static ReplayGuard replayGuard() {
        return new ReplayGuard(REPLAY_MILLIS, REPLAY_CAPACITY);
    }

    public void start() throws IOException {
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(host, port), BACKLOG);
        server = socket;
        workers = new ThreadPoolExecutor(MAX_CONNECTIONS, MAX_CONNECTIONS, IDLE_SECONDS,
                TimeUnit.SECONDS, new ArrayBlockingQueue<>(WAITING_CONNECTIONS),
                worker("VoteBridge Votifier worker"));
        workers.allowCoreThreadTimeOut(true);
        Thread acceptor = worker("VoteBridge Votifier").newThread(this::accept);
        acceptor.start();
    }

    public String boundAddress() {
        ServerSocket socket = server;
        if (socket == null || socket.isClosed()) {
            return "";
        }
        return socket.getInetAddress().getHostAddress() + ":" + socket.getLocalPort();
    }

    public int boundPort() {
        ServerSocket socket = server;
        return socket == null ? -1 : socket.getLocalPort();
    }

    @Override
    public void close() {
        closed = true;
        ServerSocket socket = server;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // best effort
            }
        }
        if (workers != null) {
            workers.shutdownNow();
        }
        // A stopping server drops its scheduled tasks, and the site does not send these again.
        for (Runnable vote = handedOver.poll(); vote != null; vote = handedOver.poll()) {
            try {
                vote.run();
            } catch (RuntimeException error) {
                platform.warn("A vote that arrived just before the listener stopped could not be handled", error);
            }
        }
    }

    private void accept() {
        while (!closed) {
            Socket client;
            try {
                client = server.accept();
            } catch (IOException error) {
                if (closed || server.isClosed()) {
                    return;
                }
                if (acceptFailed.due(System.currentTimeMillis())) {
                    platform.warn("Votifier listener could not accept a connection", error);
                }
                if (!backOff()) {
                    return;
                }
                continue;
            }
            long acceptedAt = System.nanoTime();
            Object remote = remoteKey(client);
            if (!claim(remote)) {
                turnAway(client);
                continue;
            }
            try {
                workers.execute(() -> serve(client, remote, acceptedAt));
            } catch (RejectedExecutionException full) {
                release(remote);
                turnAway(client);
            }
        }
    }

    // Out of file handles every accept fails immediately; pause instead of spinning.
    private static boolean backOff() {
        try {
            Thread.sleep(ACCEPT_BACKOFF_MILLIS);
            return true;
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void turnAway(Socket client) {
        quietClose(client);
        int count = busy.add(System.currentTimeMillis());
        if (count > 0) {
            platform.info("Votifier turned away " + count + " connection(s) since the last note because"
                    + " too many were open at once. A vote takes well under a second, so this is"
                    + " usually a client holding connections open on purpose.");
        }
    }

    private void serve(Socket client, Object remoteKey, long acceptedAt) {
        String remote = client.getInetAddress() == null
                ? "unknown" : client.getInetAddress().getHostAddress();
        long deadline = acceptedAt + TimeUnit.MILLISECONDS.toNanos(deadlineMillis);
        try (Socket socket = client) {
            if (deadline - System.nanoTime() <= 0) {
                return;
            }
            socket.setTcpNoDelay(true);
            Inbound in = new Inbound(socket, socket.getInputStream(), deadline);
            Inbound opening = new Inbound(socket, socket.getInputStream(),
                    Math.min(deadline, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(HEAD_MILLIS)));
            OutputStream out = socket.getOutputStream();

            String challenge = challenge();
            out.write(greeting(challenge));
            out.flush();

            byte[] head = new byte[V2_MAGIC.length];
            if (!opening.readFully(head, 0, head.length)) {
                return;
            }
            if (head[0] == V2_MAGIC[0] && head[1] == V2_MAGIC[1]) {
                handleV2(in, out, challenge, remote);
            } else {
                handleV1(in, head, remote);
            }
        } catch (IOException hangUp) {
            // timeouts and disconnects are expected
        } catch (RuntimeException error) {
            if (connectionFailed.due(System.currentTimeMillis())) {
                platform.warn("Votifier connection from " + remote + " failed", error);
            }
        } finally {
            release(remoteKey);
        }
    }

    private void handleV2(Inbound in, OutputStream out, String challenge, String remote)
            throws IOException {
        byte[] size = new byte[2];
        if (!in.readFully(size, 0, size.length)) {
            reject(out, remote, "CorruptedFrameException", "vote frame is truncated");
            return;
        }
        int length = ((size[0] & 0xFF) << 8) | (size[1] & 0xFF);
        if (length == 0 || length > MAX_V2_FRAME) {
            reject(out, remote, "CorruptedFrameException", "vote frame length is out of range");
            return;
        }
        byte[] frame = new byte[length];
        if (!in.readFully(frame, 0, length)) {
            reject(out, remote, "CorruptedFrameException", "vote frame is truncated");
            return;
        }

        Map<String, Object> envelope;
        try {
            envelope = Json.object(new String(frame, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException broken) {
            reject(out, remote, "VoteRequestException", "vote is not valid JSON");
            return;
        }
        String payload = Json.text(envelope, "payload");
        String signature = Json.text(envelope, "signature");
        if (payload == null || signature == null) {
            reject(out, remote, "VoteRequestException", "vote is missing payload or signature");
            return;
        }
        if (token.isEmpty()) {
            reject(out, remote, "VoteRequestException", "this server has no votifier token configured");
            return;
        }
        if (!signatureMatches(payload, signature)) {
            reject(out, remote, "VoteRequestException", "signature is not valid");
            return;
        }

        Map<String, Object> vote;
        try {
            vote = Json.object(payload);
        } catch (IllegalArgumentException broken) {
            reject(out, remote, "VoteRequestException", "vote payload is not valid JSON");
            return;
        }
        if (!equalConstantTime(challenge, Json.text(vote, "challenge"))) {
            reject(out, remote, "VoteRequestException", "challenge is not the one this server sent");
            return;
        }
        String username = Json.text(vote, "username");
        if (username == null || username.isBlank()) {
            reject(out, remote, "VoteRequestException", "vote has no username");
            return;
        }

        long stamp = Json.number(vote, "timestamp", -1);
        String timestamp = stamp >= 0 ? Long.toString(stamp) : Json.text(vote, "timestamp");
        deliver(username.trim(), Json.text(vote, "serviceName"), "Votifier v2", timestamp);
        out.write(OK.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    // v1 clients read no answer, so a bad block can only be logged.
    private void handleV1(Inbound in, byte[] head, String remote) throws IOException {
        if (keys == null) {
            return;
        }
        int block = keys.blockBytes();
        if (block < head.length || block > MAX_V1_BLOCK) {
            return;
        }
        byte[] encrypted = new byte[block];
        System.arraycopy(head, 0, encrypted, 0, head.length);
        if (!in.readFully(encrypted, head.length, block - head.length)) {
            return;
        }

        String plain;
        try {
            Cipher cipher = Cipher.getInstance(V1_CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, keys.privateKey());
            plain = new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException broken) {
            drop(undecryptable, remote, "the v1 block could not be decrypted",
                    " If real votes are missing, the vote site may still have an older public key than "
                    + keys.publicKeyFile() + ".");
            return;
        }
        String[] parts = plain.split("\n");
        if (parts.length < V1_MIN_PARTS || !V1_OPCODE.equals(parts[0]) || parts[2].isBlank()) {
            drop(notAVote, remote, "the v1 block was not a Votifier vote block", "");
            return;
        }
        if (!replays.firstSeen(encrypted, System.currentTimeMillis())) {
            drop(replayed, remote, "the v1 block repeats one that was already counted", "");
            return;
        }
        deliver(parts[2].trim(), parts[1], "Votifier v1", parts.length > 4 ? parts[4] : null);
    }

    private void drop(Rejections kind, String remote, String reason, String hint) {
        Debug.rejected(platform, debug, remote, reason);
        int count = kind.add(System.currentTimeMillis());
        if (count > 0) {
            platform.info("Votifier dropped " + count + " connection(s) since the last note, the latest"
                    + " from " + remote + ": " + reason + "." + hint);
        }
    }

    private void deliver(String username, String service, String path, String timestamp) {
        String source = service == null || service.isBlank() ? "unknown" : service.trim();
        Debug.vote(platform, debug, path, username, source);
        VoteSink target = sink.get();
        if (target == null) {
            return;
        }
        Instant sent = VoteInput.sentCastAt(timestamp, Instant.now());
        Runnable vote = () -> target.acceptVotifier(username, source, sent);
        handedOver.add(vote);
        try {
            platform.sync(() -> {
                if (handedOver.remove(vote)) {
                    vote.run();
                }
            });
        } catch (RuntimeException refused) {
            handedOver.remove(vote);
            throw refused;
        }
    }

    // The HMAC covers the payload string exactly as received; re-serialising it would not match.
    private boolean signatureMatches(String payload, String signature) {
        byte[] given;
        try {
            given = Base64.getDecoder().decode(signature);
        } catch (IllegalArgumentException notBase64) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), HMAC));
            return MessageDigest.isEqual(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)), given);
        } catch (GeneralSecurityException unusable) {
            platform.warn("HMAC-SHA256 is not available, so signed votes cannot be checked", unusable);
            return false;
        }
    }

    private static boolean equalConstantTime(String expected, String given) {
        if (given == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }

    // Clients differ in which field they read: errorMessage (JavaScript) or error (PHP, Go).
    private void reject(OutputStream out, String remote, String cause, String message)
            throws IOException {
        Debug.rejected(platform, debug, remote, message);
        Map<String, String> error = new LinkedHashMap<>();
        error.put("status", "error");
        error.put("cause", cause);
        error.put("error", message);
        error.put("errorMessage", message);
        out.write(Json.write(error).getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private String challenge() {
        byte[] bytes = new byte[CHALLENGE_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    // Some clients read at most 64 bytes, so this must stay one short line in one write.
    private static byte[] greeting(String challenge) {
        return ("VOTIFIER 2.0 " + challenge + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static Object remoteKey(Socket client) {
        InetAddress address = client.getInetAddress();
        if (address == null) {
            return "unknown";
        }
        if (address instanceof Inet6Address) {
            return ByteBuffer.wrap(Arrays.copyOf(address.getAddress(), IPV6_PREFIX_BYTES));
        }
        return address;
    }

    private boolean claim(Object remote) {
        synchronized (open) {
            int count = open.getOrDefault(remote, 0);
            if (count >= perRemote) {
                return false;
            }
            open.put(remote, count + 1);
            return true;
        }
    }

    private void release(Object remote) {
        synchronized (open) {
            open.computeIfPresent(remote, (key, count) -> count <= 1 ? null : count - 1);
        }
    }

    private static void quietClose(Socket client) {
        try {
            client.close();
        } catch (IOException ignored) {
            // already being turned away
        }
    }

    /** Reads that share one deadline. */
    private record Inbound(Socket socket, InputStream in, long deadline) {

        boolean readFully(byte[] target, int offset, int length) throws IOException {
            int done = 0;
            while (done < length) {
                long left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (left <= 0) {
                    throw new SocketTimeoutException("Votifier connection passed its deadline");
                }
                socket.setSoTimeout((int) Math.min(left, Integer.MAX_VALUE));
                int read = in.read(target, offset + done, length - done);
                if (read < 0) {
                    return false;
                }
                done += read;
            }
            return true;
        }
    }

    private static ThreadFactory worker(String name) {
        return task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
