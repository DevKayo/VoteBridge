package dev.devkayo.votebridge.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Yaml;
import dev.devkayo.votebridge.common.proxy.ForwardSender;
import dev.devkayo.votebridge.common.proxy.ForwardingSink;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import dev.devkayo.votebridge.common.proxy.ProxyVoteReceiver;
import dev.devkayo.votebridge.common.reward.PlatformDispatcher;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.store.VoteStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProxyForwardingIntegrationTest {

    private static final String SECRET = "the-one-both-sides-have";
    private static final String SITE = "minecraftvote.net";

    private static final String PROXY_CONFIG = """
            execute: SERVER
            proxy:
              secret: "%s"
            rewards:
              default:
                commands: ["give {player} diamond 1"]
            offline:
              queue: true
              max-per-player: 50
            """;

    private static final String BACKEND_CONFIG = """
            proxy:
              secret: "%s"
            rewards:
              default:
                commands: ["backend-reward {player} {site}"]
              sites:
                "minecraftvote.net":
                  commands: ["backend-double {player}"]
            """;

    private static final class Backbone implements ForwardSender {

        final List<byte[]> payloads = new ArrayList<>();
        final List<String> channels = new ArrayList<>();
        boolean connected = true;

        @Override
        public boolean send(String player, String channel, byte[] payload) {
            if (!connected) {
                return false;
            }
            channels.add(channel);
            payloads.add(payload);
            return true;
        }

        @Override
        public boolean connected(String player) {
            return connected;
        }
    }

    private static final class ProxyClock {
        long now = System.currentTimeMillis();
    }

    private record Proxy(TestPlatform platform, VoteStore store, ForwardingSink sink, Backbone wire, ProxyClock clock) {
    }

    private record Backend(TestPlatform platform, VoteService service, ProxyVoteListener listener,
            List<byte[]> replies) {
    }

    @Test
    void backendUsesItsOwnRewards(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        deliver(proxy, backend);

        assertEquals(List.of("backend-double Notch"), backend.platform().commands);
        assertTrue(proxy.platform().commands.isEmpty(),
                "proxy ran rewards: " + proxy.platform().commands);
    }

    @Test
    void backendFallsBackToItsDefaultReward(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");

        proxy.sink().accept("Notch", "another-list.com", true, Instant.now());
        deliver(proxy, backend);

        assertEquals(List.of("backend-reward Notch another-list.com"), backend.platform().commands);
    }

    @Test
    void mismatchedSecretIsRejected(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, "what-the-backend-has", "Notch");

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        deliver(proxy, backend);

        assertTrue(backend.platform().commands.isEmpty(), backend.platform().commands.toString());
        assertTrue(backend.platform().notes.stream()
                        .anyMatch(note -> note.contains("different proxy.secret")),
                backend.platform().notes.toString());
    }

    @Test
    void voteWithoutBackendIsQueuedAndHandedOutOnce(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");
        proxy.wire().connected = false;

        proxy.sink().accept("Notch", SITE, true, Instant.now());

        assertEquals(1, proxy.store().queueSize("Notch"));
        assertTrue(proxy.wire().payloads.isEmpty());

        proxy.wire().connected = true;
        assertEquals(1, proxy.sink().claim("Notch"));
        deliver(proxy, backend);

        assertEquals(List.of("backend-double Notch"), backend.platform().commands);
        assertEquals(0, proxy.store().queueSize("Notch"));
        assertEquals(0, proxy.sink().claim("Notch"));
        assertEquals(1, proxy.wire().payloads.size());
    }

    @Test
    void duplicateVoteIsRewardedOnce(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        deliver(proxy, backend);
        deliver(proxy, backend);

        assertEquals(List.of("backend-double Notch"), backend.platform().commands);
    }

    @Test
    void bothSidesUseSameChannel(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        String fromProxy = proxy.wire().channels.get(0);

        backend.listener().onPluginMessageReceived(
                fromProxy + "-renamed", null, proxy.wire().payloads.get(0));
        assertTrue(backend.platform().commands.isEmpty(), "another channel must be ignored");

        backend.listener().onPluginMessageReceived(fromProxy, null, proxy.wire().payloads.get(0));
        assertFalse(backend.platform().commands.isEmpty(), "channel rejected: " + fromProxy);
        assertEquals(ProxyVoteMessage.CHANNEL, fromProxy);
    }

    @Test
    void firstForwardedVoteIsLoggedOnce(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        proxy.sink().accept("Notch", SITE, true, Instant.now().plusSeconds(1));
        deliver(proxy, backend);

        List<String> greetings = backend.platform().notes.stream()
                .filter(note -> note.contains("first vote forwarded"))
                .toList();
        assertEquals(1, greetings.size(), backend.platform().notes.toString());
        assertTrue(greetings.get(0).contains("Notch"), greetings.get(0));
    }

    @Test
    void allQueuedVotesFromOneSiteArePaidOnJoin(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");
        proxy.wire().connected = false;
        for (int i = 0; i < 4; i++) {
            proxy.sink().accept("Notch", "another-list.com", true, Instant.now());
        }

        proxy.wire().connected = true;
        proxy.sink().claim("Notch");
        deliver(proxy, backend);

        assertEquals(4, backend.platform().commands.size(), backend.platform().commands.toString());
    }

    @Test
    void unconfirmedVoteIsRequeuedAndPaidOnceAfterFix(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend wrong = backend(folder, "what-the-backend-has", "Notch");

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        deliver(proxy, wrong);
        proxy.clock().now += ForwardingSink.ACK_TIMEOUT_MILLIS;
        proxy.sink().sweep();

        assertTrue(wrong.platform().commands.isEmpty());
        assertEquals(1, proxy.store().queueSize("Notch"));

        Backend fixed = backend(folder, SECRET, "Notch");
        proxy.wire().payloads.clear();
        proxy.wire().channels.clear();
        proxy.sink().claim("Notch");
        deliver(proxy, fixed);
        proxy.clock().now += ForwardingSink.ACK_TIMEOUT_MILLIS;
        proxy.sink().sweep();

        assertEquals(List.of("backend-double Notch"), fixed.platform().commands);
        assertEquals(0, proxy.store().queueSize("Notch"));
    }

    @Test
    void confirmedVoteIsNotRequeued(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        deliver(proxy, backend);
        proxy.clock().now += ForwardingSink.ACK_TIMEOUT_MILLIS * 10;
        proxy.sink().sweep();

        assertEquals(0, proxy.store().queueSize("Notch"));
    }

    @Test
    void lateAckRemovesVoteFromQueue(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        proxy.clock().now += ForwardingSink.ACK_TIMEOUT_MILLIS;
        proxy.sink().sweep();
        assertEquals(1, proxy.store().queueSize("Notch"));

        deliver(proxy, backend);

        assertEquals(0, proxy.store().queueSize("Notch"));
        assertEquals(List.of("backend-double Notch"), backend.platform().commands);
    }

    @Test
    void aResendAfterALostAckIsNotPaidTwice(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);
        Backend backend = backend(folder, SECRET, "Notch");

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        deliverLatest(proxy, backend, false);
        proxy.clock().now += ForwardingSink.ACK_TIMEOUT_MILLIS;
        proxy.sink().sweep();
        assertEquals(1, proxy.store().queueSize("Notch"));

        // The backend restarts in between, so only what it saved can recognise the vote.
        backend.service().store().flush();
        Backend restarted = backend(folder, SECRET, "Notch");
        proxy.sink().claim("Notch");
        deliverLatest(proxy, restarted, true);
        proxy.clock().now += ForwardingSink.ACK_TIMEOUT_MILLIS;
        proxy.sink().sweep();

        assertEquals(List.of("backend-double Notch"), backend.platform().commands);
        assertTrue(restarted.platform().commands.isEmpty(), restarted.platform().commands.toString());
        assertEquals(0, proxy.store().queueSize("Notch"));
        assertEquals(1, restarted.service().votes("Notch").total());
        assertEquals(1, proxy.store().votes("Notch").total());
    }

    @Test
    void everySendOfAVoteCarriesTheSameNonce(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        proxy.clock().now += ForwardingSink.ACK_TIMEOUT_MILLIS;
        proxy.sink().sweep();
        proxy.sink().claim("Notch");

        assertEquals(2, proxy.wire().payloads.size());
        long now = proxy.clock().now;
        assertEquals(ProxyVoteMessage.decode(proxy.wire().payloads.get(0), SECRET, now).nonce(),
                ProxyVoteMessage.decode(proxy.wire().payloads.get(1), SECRET, now).nonce());
    }

    @Test
    void pendingVotesSurviveShutdown(@TempDir Path folder) throws Exception {
        Proxy proxy = proxy(folder, SECRET);

        proxy.sink().accept("Notch", SITE, true, Instant.now());
        proxy.sink().returnPending();

        assertEquals(1, proxy.store().queueSize("Notch"));
    }

    private static void deliver(Proxy proxy, Backend backend) {
        for (int index = 0; index < proxy.wire().payloads.size(); index++) {
            backend.listener().onPluginMessageReceived(
                    proxy.wire().channels.get(index), null, proxy.wire().payloads.get(index));
        }
        for (byte[] reply : backend.replies()) {
            proxy.sink().acknowledge(reply);
        }
        backend.replies().clear();
    }

    private static void deliverLatest(Proxy proxy, Backend backend, boolean ackArrives) {
        int last = proxy.wire().payloads.size() - 1;
        backend.listener().onPluginMessageReceived(
                proxy.wire().channels.get(last), null, proxy.wire().payloads.get(last));
        if (ackArrives) {
            for (byte[] reply : backend.replies()) {
                proxy.sink().acknowledge(reply);
            }
        }
        backend.replies().clear();
    }

    private static Proxy proxy(Path folder, String secret) throws IOException {
        TestPlatform platform = new TestPlatform();
        PluginConfig config = parse(PROXY_CONFIG.formatted(secret));
        VoteStore store = store(folder.resolve("proxy"));
        Backbone wire = new Backbone();
        ProxyClock clock = new ProxyClock();
        return new Proxy(platform, store, new ForwardingSink(platform, store, () -> config, wire, () -> clock.now),
                wire, clock);
    }

    private static Backend backend(Path folder, String secret, String... online) throws IOException {
        return backendWith(folder.resolve("backend"), BACKEND_CONFIG.formatted(secret), online);
    }

    private static Backend backendWith(Path folder, String yaml, String... online) throws IOException {
        TestPlatform platform = new TestPlatform();
        platform.online.addAll(List.of(online));
        PluginConfig config = parse(yaml);
        VoteService service = new VoteService(platform, store(folder),
                new RewardEngine(new PlatformDispatcher(platform)), config);
        ProxyVoteReceiver receiver = new ProxyVoteReceiver(
                platform, service::config, () -> service, folder.resolve("config.yml"));
        List<byte[]> replies = new ArrayList<>();
        return new Backend(platform, service, new ProxyVoteListener(receiver, (player, ack) -> replies.add(ack)),
                replies);
    }

    private static VoteStore store(Path folder) throws IOException {
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        store.load();
        return store;
    }

    private static PluginConfig parse(String yaml) {
        PluginConfig config = ConfigLoader.parse(Yaml.read(new StringReader(yaml)));
        assertNotNull(config);
        return config;
    }
}
