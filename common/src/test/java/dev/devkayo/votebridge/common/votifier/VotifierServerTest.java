package dev.devkayo.votebridge.common.votifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.crypto.Cipher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VotifierServerTest {

    private static final String TOKEN = "k3pMZ7qvS1xTbA9d";
    private static final String VOTE = "Steve@minecraftvote.net/votifier";
    private static final int SOCKET_TIMEOUT_MILLIS = 700;
    private static final long VOTE_WAIT_MILLIS = 2_000L;
    private static final long TRICKLE_MILLIS = 100L;
    private static final int DEFAULT_DEADLINE_FOR_IDLE = VotifierServer.DEFAULT_DEADLINE_MILLIS;
    private static final long CLOSE_MARGIN_MILLIS = 500L;

    private TestPlatform platform;
    private RecordingSink sink;
    private VotifierKeys keys;
    private VotifierServer server;
    private int port;
    private final List<AutoCloseable> extra = new ArrayList<>();

    @BeforeEach
    void start(@TempDir Path folder) throws Exception {
        platform = new TestPlatform();
        sink = new RecordingSink();
        keys = VotifierKeys.loadOrCreate(folder.resolve("rsa"));
        server = new VotifierServer(
                platform, "127.0.0.1", 0, TOKEN, keys, () -> sink, SOCKET_TIMEOUT_MILLIS, true);
        server.start();
        port = server.boundPort();
    }

    @AfterEach
    void stop() throws Exception {
        for (AutoCloseable open : extra) {
            open.close();
        }
        server.close();
    }

    @Test
    void greetingIsThreeTokensAndOneNewline() throws Exception {
        try (VotifierClient client = new VotifierClient(port)) {
            String greeting = client.greeting();
            assertTrue(greeting.endsWith("\n"), greeting);
            assertEquals(1, greeting.chars().filter(symbol -> symbol == '\n').count());
            assertTrue(greeting.getBytes(StandardCharsets.UTF_8).length <= 64, greeting);

            String[] tokens = greeting.substring(0, greeting.length() - 1).split(" ");
            assertEquals(3, tokens.length, greeting);
            assertEquals("VOTIFIER", tokens[0]);
            assertEquals("2.0", tokens[1]);
            assertTrue(tokens[2].length() <= 40 && !tokens[2].isBlank(), tokens[2]);
        }
    }

    @Test
    void acceptsSignedVote() throws Exception {
        try (VotifierClient client = new VotifierClient(port)) {
            client.sendV2(VotifierClient.envelope(payload(client.challenge()), TOKEN));
            assertEquals("{\"status\":\"ok\"}", client.response());
        }
        assertEquals(VOTE, sink.awaitVote(VOTE_WAIT_MILLIS));
    }

    @Test
    void aVoteTheMainThreadNeverTookIsHandledOnClose() throws Exception {
        TestPlatform stuck = new TestPlatform() {
            @Override
            public void sync(Runnable task) {
                // a server that stops before its next tick
            }
        };
        try (VotifierServer stopping = new VotifierServer(
                stuck, "127.0.0.1", 0, TOKEN, null, () -> sink, SOCKET_TIMEOUT_MILLIS, false)) {
            stopping.start();
            try (VotifierClient client = new VotifierClient(stopping.boundPort())) {
                client.sendV2(VotifierClient.envelope(payload(client.challenge()), TOKEN));
                assertEquals("{\"status\":\"ok\"}", client.response());
            }
            assertTrue(sink.empty());
        }
        assertEquals(VOTE, sink.awaitVote(VOTE_WAIT_MILLIS));
    }

    @Test
    void acceptsPayloadWithTrailingNewlineAndEscapedSlashes() throws Exception {
        try (VotifierClient client = new VotifierClient(port)) {
            String payload = "{\"serviceName\":\"minecraftvote.net\",\"username\":\"Steve\","
                    + "\"address\":\"https:\\/\\/minecraftvote.net\\/vote\",\"timestamp\":"
                    + System.currentTimeMillis() + ",\"challenge\":\"" + client.challenge() + "\"}\n";
            client.sendV2(VotifierClient.envelope(payload, TOKEN));
            assertEquals("{\"status\":\"ok\"}", client.response());
        }
        assertEquals(VOTE, sink.awaitVote(VOTE_WAIT_MILLIS));
    }

    @Test
    void rejectsWrongSignature() throws Exception {
        try (VotifierClient client = new VotifierClient(port)) {
            String payload = payload(client.challenge());
            client.sendV2(Json.write(Map.of(
                    "payload", payload,
                    "signature", VotifierClient.sign(payload, "another-token"))));
            assertError(client.response(), "signature is not valid");
        }
        assertTrue(sink.empty());
    }

    @Test
    void rejectsWrongChallenge() throws Exception {
        try (VotifierClient client = new VotifierClient(port)) {
            client.sendV2(VotifierClient.envelope(payload("not-the-challenge"), TOKEN));
            assertError(client.response(), "challenge is not the one this server sent");
        }
        assertTrue(sink.empty());
    }

    @Test
    void rejectsOversizedFrame() throws Exception {
        try (VotifierClient client = new VotifierClient(port)) {
            // 40000 is negative as a signed short.
            client.sendV2Header(40_000);
            assertError(client.response(), "out of range");
        }
        assertTrue(sink.empty());
    }

    @Test
    void rejectsTruncatedFrame() throws Exception {
        try (VotifierClient client = new VotifierClient(port)) {
            client.sendV2Header(200);
            client.sendRaw("{\"payload\":\"".getBytes(StandardCharsets.UTF_8));
            assertError(client.response(), "truncated");
        }
        assertTrue(sink.empty());
    }

    @Test
    void acceptsEncryptedVote() throws Exception {
        try (VotifierClient client = new VotifierClient(port)) {
            client.sendV1(keys.publicKey(), "VOTE\nminecraftvote.net\nSteve\n1.2.3.4\n"
                    + System.currentTimeMillis() + "\n");
            assertEquals("", client.response());
        }
        assertEquals(VOTE, sink.awaitVote(VOTE_WAIT_MILLIS));
    }

    @Test
    void rejectsEncryptedBlockThatIsNotAVote() throws Exception {
        try (VotifierClient client = new VotifierClient(port)) {
            client.sendV1(keys.publicKey(), "PING\nminecraftvote.net\nSteve\n1.2.3.4\n1\n");
            client.response();
        }
        assertNull(sink.awaitVote(SOCKET_TIMEOUT_MILLIS));
        assertTrue(platform.noted("was not a Votifier vote block"), platform.notes().toString());
    }

    @Test
    void firstBytesDecideTheVersion() throws Exception {
        byte[] block = new byte[keys.blockBytes()];
        block[0] = 0x73;
        block[1] = 0x3B;
        try (VotifierClient client = new VotifierClient(port)) {
            client.sendRaw(block);
            assertEquals("", client.response());
        }
        assertTrue(platform.noted("could not be decrypted"), platform.notes().toString());
        assertTrue(sink.empty());
    }

    @Test
    void rejectsVoteWithoutToken() throws Exception {
        VotifierServer open = new VotifierServer(
                platform, "127.0.0.1", 0, "", keys, () -> sink, SOCKET_TIMEOUT_MILLIS, false);
        open.start();
        try (VotifierClient client = new VotifierClient(open.boundPort())) {
            client.sendV2(VotifierClient.envelope(payload(client.challenge()), TOKEN));
            assertError(client.response(), "no votifier token");
        } finally {
            open.close();
        }
        assertTrue(sink.empty());
    }

    @Test
    void idleConnectionsDoNotBlockAVote() throws Exception {
        // Per-address cap lifted, since the vote also comes from 127.0.0.1.
        VotifierServer roomy = started(DEFAULT_DEADLINE_FOR_IDLE, 100, true);
        for (int index = 0; index < 12; index++) {
            idle(roomy.boundPort());
        }
        try (VotifierClient client = new VotifierClient(roomy.boundPort())) {
            client.sendV2(VotifierClient.envelope(payload(client.challenge()), TOKEN));
            assertEquals("{\"status\":\"ok\"}", client.response());
        }
        assertEquals(VOTE, sink.awaitVote(VOTE_WAIT_MILLIS));
    }

    @Test
    void tricklingConnectionIsClosedAtTheDeadline() throws Exception {
        Socket socket = idle(port);
        socket.setSoTimeout((int) TRICKLE_MILLIS);
        InputStream in = socket.getInputStream();
        OutputStream out = socket.getOutputStream();
        readGreeting(in);
        long start = System.nanoTime();
        out.write(new byte[] {0x73, 0x3A, 0x20, 0x00});
        boolean closed = false;
        while (!closed && elapsedMillis(start) < 4 * SOCKET_TIMEOUT_MILLIS) {
            try {
                out.write('x');
                out.flush();
                closed = in.read() < 0;
            } catch (SocketTimeoutException stillOpen) {
                // the server is still reading, send the next byte
            } catch (SocketException reset) {
                closed = true;
            }
        }
        assertTrue(closed, "connection was still open after " + elapsedMillis(start) + " ms");
        assertTrue(elapsedMillis(start) < SOCKET_TIMEOUT_MILLIS + CLOSE_MARGIN_MILLIS,
                "closed only after " + elapsedMillis(start) + " ms");
    }

    @Test
    void capsOpenConnectionsPerAddress() throws Exception {
        List<VotifierClient> held = new ArrayList<>();
        for (int index = 0; index < VotifierServer.PER_REMOTE; index++) {
            VotifierClient client = new VotifierClient(port);
            extra.add(client);
            held.add(client);
            assertTrue(client.greeting().startsWith("VOTIFIER"), client.greeting());
        }
        try (VotifierClient over = new VotifierClient(port)) {
            assertEquals("", over.greeting());
        }

        held.get(0).close();
        long start = System.nanoTime();
        String greeting = "";
        while (greeting.isEmpty() && elapsedMillis(start) < VOTE_WAIT_MILLIS) {
            try (VotifierClient again = new VotifierClient(port)) {
                greeting = again.greeting();
            }
        }
        assertTrue(greeting.startsWith("VOTIFIER"), "slot was not released: " + greeting);
    }

    @Test
    void undecryptableBlocksAreLoggedOncePerInterval() throws Exception {
        VotifierServer quiet = started(SOCKET_TIMEOUT_MILLIS, VotifierServer.PER_REMOTE, false);
        for (int index = 0; index < 5; index++) {
            try (VotifierClient client = new VotifierClient(quiet.boundPort())) {
                client.sendRaw(new byte[keys.blockBytes()]);
                client.response();
            }
        }
        List<String> lines = platform.notes().stream()
                .filter(note -> note.contains("could not be decrypted")).toList();
        assertEquals(1, lines.size(), platform.notes().toString());
    }

    @Test
    void rejectsReplayedEncryptedVote() throws Exception {
        byte[] block = encrypt("VOTE\nminecraftvote.net\nSteve\n1.2.3.4\n"
                + System.currentTimeMillis() + "\n");
        for (int send = 0; send < 2; send++) {
            try (VotifierClient client = new VotifierClient(port)) {
                client.sendRaw(block);
                client.response();
            }
        }
        assertEquals(VOTE, sink.awaitVote(VOTE_WAIT_MILLIS));
        assertNull(sink.awaitVote(SOCKET_TIMEOUT_MILLIS));
        assertTrue(platform.noted("repeats one that was already counted"), platform.notes().toString());
    }

    private VotifierServer started(int deadlineMillis, int perRemote, boolean debug) throws IOException {
        VotifierServer another = new VotifierServer(
                platform, "127.0.0.1", 0, TOKEN, keys, () -> sink, deadlineMillis, perRemote, debug);
        another.start();
        extra.add(another);
        return another;
    }

    private Socket idle(int target) throws IOException {
        Socket socket = new Socket("127.0.0.1", target);
        extra.add(socket);
        return socket;
    }

    private byte[] encrypt(String block) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, keys.publicKey());
        return cipher.doFinal(block.getBytes(StandardCharsets.UTF_8));
    }

    private static void readGreeting(InputStream in) throws IOException {
        int symbol;
        do {
            symbol = in.read();
        } while (symbol >= 0 && symbol != '\n');
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static String payload(String challenge) {
        return "{\"username\":\"Steve\",\"serviceName\":\"minecraftvote.net\",\"address\":\"1.2.3.4\","
                + "\"timestamp\":" + System.currentTimeMillis()
                + ",\"challenge\":\"" + challenge + "\"}";
    }

    private static void assertError(String response, String reason) {
        assertNotNull(response);
        Map<String, Object> error = Json.object(response);
        assertEquals("error", Json.text(error, "status"), response);
        assertNotNull(Json.text(error, "cause"), response);
        assertTrue(Json.text(error, "error").contains(reason), response);
        assertEquals(Json.text(error, "error"), Json.text(error, "errorMessage"), response);
    }
}
