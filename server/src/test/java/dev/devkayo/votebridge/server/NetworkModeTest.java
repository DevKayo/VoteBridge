package dev.devkayo.votebridge.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Yaml;
import dev.devkayo.votebridge.common.proxy.ForwardSender;
import dev.devkayo.votebridge.common.proxy.ForwardingSink;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import dev.devkayo.votebridge.common.proxy.ProxyVoteReceiver;
import dev.devkayo.votebridge.common.reward.PlatformDispatcher;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.store.TopVoter;
import dev.devkayo.votebridge.common.store.VoteStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A proxy with two backends: the proxy counts, the backends pay out. */
class NetworkModeTest {

    private static final String SECRET = "the-one-both-sides-have";
    private static final String SITE = "minecraftvote.net";

    private static final String PROXY_CONFIG = """
            execute: SERVER
            proxy:
              secret: "%s"
            """.formatted(SECRET);

    private static final String BACKEND_CONFIG = """
            proxy:
              secret: "%s"
            rewards:
              default:
                commands: ["reward {player} {votes} {votes_month}"]
            milestones:
              enabled: true
              period: TOTAL
              steps:
                2: { commands: ["milestone {player} {count}"] }
                3: { commands: ["milestone {player} {count}"] }
            vote-party:
              enabled: true
              votes-needed: 3
              commands: ["party {player}"]
              broadcast: ""
            """.formatted(SECRET);

    /** Delivers every message to the backend the player is on, like a proxy connection does. */
    private static final class Network implements ForwardSender {

        final List<Backend> backends = new ArrayList<>();
        final Map<String, Backend> on = new HashMap<>();
        final List<byte[]> acks = new ArrayList<>();

        @Override
        public boolean send(String player, String channel, byte[] payload) {
            Backend backend = on.get(player);
            if (backend == null) {
                return false;
            }
            backend.listener().onPluginMessageReceived(channel, null, payload);
            acks.addAll(backend.replies());
            backend.replies().clear();
            return true;
        }

        @Override
        public boolean connected(String player) {
            return on.containsKey(player);
        }
    }

    private record Backend(TestPlatform platform, VoteService service, ProxyVoteListener listener,
            List<byte[]> replies) {
    }

    private record Proxy(VoteStore store, ForwardingSink sink, Network network) {

        void vote(String player) {
            sink.accept(player, SITE, true, Instant.now());
            confirm();
        }

        void confirm() {
            List<byte[]> acks = new ArrayList<>(network.acks);
            network.acks.clear();
            acks.forEach(sink::acknowledge);
        }

        void move(String player, Backend backend) {
            network.on.put(player, backend);
            backend.platform().online.add(player);
        }
    }

    @Test
    void countsAgreeAcrossTwoBackends(@TempDir Path folder) throws IOException {
        Proxy proxy = proxy(folder);
        Backend lobby = backend(folder.resolve("lobby"));
        Backend survival = backend(folder.resolve("survival"));

        proxy.move("Notch", lobby);
        proxy.vote("Notch");
        proxy.move("Notch", survival);
        proxy.vote("Notch");
        proxy.move("Notch", lobby);
        proxy.vote("Notch");

        assertEquals(List.of("reward Notch 1 1", "reward Notch 3 3", "milestone Notch 3"),
                lobby.platform().commands.stream().filter(command -> !command.startsWith("party")).toList());
        assertEquals(List.of("reward Notch 2 2", "milestone Notch 2"), survival.platform().commands);
        assertEquals(3, proxy.store().votes("Notch").total());
        assertEquals(3, lobby.service().votes("Notch").total());
        assertEquals(2, survival.service().votes("Notch").total(), "updated on the next vote or join");
    }

    @Test
    void theVotePartyStartsOncePerNetwork(@TempDir Path folder) throws IOException {
        Proxy proxy = proxy(folder);
        Backend lobby = backend(folder.resolve("lobby"));
        Backend survival = backend(folder.resolve("survival"));
        proxy.move("Notch", lobby);
        proxy.move("jeb_", survival);

        for (int round = 0; round < 3; round++) {
            proxy.vote("Notch");
            proxy.vote("jeb_");
        }

        long parties = parties(lobby) + parties(survival);
        assertEquals(2, parties, "six votes with votes-needed 3");
        assertEquals(List.of("party jeb_"), survival.platform().commands.stream()
                .filter(command -> command.startsWith("party")).toList().subList(0, 1));
        assertEquals(0, survival.service().partyVotes());
    }

    @Test
    void aJoinBringsTheProxyNumbersToTheBackend(@TempDir Path folder) throws IOException {
        Proxy proxy = proxy(folder);
        Backend lobby = backend(folder.resolve("lobby"));
        Backend survival = backend(folder.resolve("survival"));
        proxy.move("Notch", lobby);
        proxy.vote("Notch");
        proxy.vote("Notch");

        proxy.move("Notch", survival);
        proxy.sink().sync("Notch", 10);

        VoteStore store = survival.service().store();
        assertEquals(2, store.votes("Notch").total());
        assertEquals(2, store.votes("Notch").month());
        assertTrue(store.lastVotes("Notch").site(SITE) != null);
        assertEquals(List.of(new TopVoter("Notch", 2)), store.topThisMonth(5));
        assertEquals(2, survival.service().partyVotes());
    }

    @Test
    void aVoteForAnOfflinePlayerGetsItsNumbersWhenHandedOver(@TempDir Path folder) throws IOException {
        Proxy proxy = proxy(folder);
        Backend lobby = backend(folder.resolve("lobby"));

        proxy.vote("Notch");
        assertEquals(0, proxy.store().votes("Notch").total());
        assertEquals(1, proxy.store().queueSize("Notch"));

        proxy.move("Notch", lobby);
        proxy.sink().claim("Notch");
        proxy.confirm();

        assertEquals(1, proxy.store().votes("Notch").total());
        assertEquals(List.of("reward Notch 1 1"), lobby.platform().commands);
    }

    @Test
    void aResentVoteKeepsItsNumbers(@TempDir Path folder) throws IOException {
        Proxy proxy = proxy(folder);
        Backend lobby = backend(folder.resolve("lobby"));
        Backend deaf = backend(folder.resolve("deaf"), BACKEND_CONFIG.replace(SECRET, "another-secret"));
        proxy.move("Notch", deaf);
        proxy.sink().accept("Notch", SITE, true, Instant.now());
        proxy.sink().returnPending();
        assertEquals(1, proxy.store().votes("Notch").total());

        proxy.move("Notch", lobby);
        proxy.sink().claim("Notch");
        proxy.confirm();

        assertEquals(1, proxy.store().votes("Notch").total(), "counted once, not again on the resend");
        assertEquals(List.of("reward Notch 1 1"), lobby.platform().commands);
    }

    @Test
    void aResendAfterTheJoinSyncIsNotCountedTwice(@TempDir Path folder) throws IOException {
        Proxy proxy = proxy(folder);
        Backend deaf = backend(folder.resolve("deaf"), BACKEND_CONFIG.replace(SECRET, "another-secret"));
        Backend survival = backend(folder.resolve("survival"));
        proxy.move("Notch", survival);
        proxy.vote("Notch");
        proxy.move("Notch", deaf);
        proxy.sink().accept("Notch", SITE, true, Instant.now());
        proxy.sink().returnPending();

        proxy.move("Notch", survival);
        proxy.sink().sync("Notch", 10);
        proxy.sink().claim("Notch");
        proxy.confirm();

        assertEquals(2, proxy.store().votes("Notch").total());
        assertEquals(List.of("reward Notch 1 1", "reward Notch 2 2", "milestone Notch 2"),
                survival.platform().commands);
    }

    @Test
    void aVoteResentInTheNextMonthDoesNotBringTheOldMonthAlong(@TempDir Path folder) throws IOException {
        Instant[] now = {Instant.parse("2026-11-30T23:00:00Z")};
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now[0];
            }
        };
        VoteStore store = new VoteStore(folder.resolve("proxy.yml"), clock);
        Network network = new Network();
        PluginConfig config = parse(PROXY_CONFIG);
        Proxy proxy = new Proxy(store, new ForwardingSink(new TestPlatform(), store, () -> config, network), network);
        Backend deaf = backend(folder.resolve("deaf"), BACKEND_CONFIG.replace(SECRET, "another-secret"));
        Backend survival = backend(folder.resolve("survival"));
        for (int vote = 0; vote < 24; vote++) {
            store.countNetworkVote("Notch");
        }
        proxy.move("Notch", deaf);
        proxy.sink().accept("Notch", SITE, true, now[0]);
        proxy.sink().returnPending();

        now[0] = Instant.parse("2026-12-01T08:00:00Z");
        proxy.move("Notch", survival);
        proxy.sink().sync("Notch", 10);
        proxy.sink().claim("Notch");
        proxy.confirm();

        assertEquals(List.of("reward Notch 25 1"), survival.platform().commands);
        assertEquals(1, store.votes("Notch").month());
    }

    @Test
    void countsFromBeforeTheNetworkAreKept(@TempDir Path folder) throws IOException {
        Proxy proxy = proxy(folder);
        Backend lobby = backend(folder.resolve("lobby"));
        for (int vote = 0; vote < 10; vote++) {
            lobby.service().store().addVote("Notch", MilestonePeriod.TOTAL);
        }
        proxy.move("Notch", lobby);

        proxy.vote("Notch");

        assertEquals(List.of("reward Notch 11 11"), lobby.platform().commands);
        assertEquals(11, proxy.store().votes("Notch").total(), "raised by the ack");
    }

    @Test
    void aVoteFromAnOutdatedProxyIsRefusedWithAClearLine(@TempDir Path folder) throws Exception {
        Backend lobby = backend(folder.resolve("lobby"));
        lobby.platform().online.add("Notch");

        lobby.listener().onPluginMessageReceived(ProxyVoteMessage.CHANNEL, null, oldVote(SECRET));

        assertTrue(lobby.platform().commands.isEmpty());
        assertTrue(lobby.replies().isEmpty(), "not acked, so the old proxy keeps the vote");
        assertTrue(lobby.platform().notes.stream().anyMatch(note -> note.contains("VoteBridge 1.1 or older")
                && note.contains("same version")), lobby.platform().notes.toString());
    }

    @Test
    void anAckFromAnOutdatedBackendIsReported(@TempDir Path folder) throws Exception {
        TestPlatform platform = new TestPlatform();
        Network network = new Network();
        VoteStore store = store(folder.resolve("proxy"));
        PluginConfig config = parse(PROXY_CONFIG);
        ForwardingSink sink = new ForwardingSink(platform, store, () -> config, network);

        sink.acknowledge(oldAck(SECRET, 42L));

        assertTrue(platform.notes.stream().anyMatch(note -> note.contains("1.1 or older")
                && note.contains("same version")), platform.notes.toString());
    }

    private static long parties(Backend backend) {
        return backend.platform().commands.stream().filter(command -> command.startsWith("party")).count();
    }

    private static byte[] oldVote(String secret) throws Exception {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(body);
        long now = System.currentTimeMillis();
        out.writeByte(1);
        out.writeUTF("Notch");
        out.writeUTF(SITE);
        out.writeLong(now);
        out.writeLong(now);
        out.writeLong(7L);
        byte[] signature = hmac(body.toByteArray(), secret);
        out.writeShort(signature.length);
        out.write(signature);
        return body.toByteArray();
    }

    private static byte[] oldAck(String secret, long nonce) throws Exception {
        byte[] body = ByteBuffer.allocate(9).put((byte) 2).putLong(nonce).array();
        ByteArrayOutputStream ack = new ByteArrayOutputStream();
        ack.writeBytes(body);
        ack.writeBytes(hmac(body, secret));
        return ack.toByteArray();
    }

    private static byte[] hmac(byte[] body, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return mac.doFinal(body);
    }

    private static Proxy proxy(Path folder) throws IOException {
        TestPlatform platform = new TestPlatform();
        PluginConfig config = parse(PROXY_CONFIG);
        VoteStore store = store(folder.resolve("proxy"));
        Network network = new Network();
        return new Proxy(store, new ForwardingSink(platform, store, () -> config, network), network);
    }

    private static Backend backend(Path folder) throws IOException {
        return backend(folder, BACKEND_CONFIG);
    }

    private static Backend backend(Path folder, String yaml) throws IOException {
        TestPlatform platform = new TestPlatform();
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
