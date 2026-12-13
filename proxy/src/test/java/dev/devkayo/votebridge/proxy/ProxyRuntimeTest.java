package dev.devkayo.votebridge.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.proxy.ForwardSender;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProxyRuntimeTest {

    private static final String SECRET = "a-shared-secret-long-enough-to-be-used";

    private static final String CONFIG = """
            debug: false
            site:
              enabled: false
            votifier:
              mode: OFF
              token: "already-set"
            execute: SERVER
            rewards:
              default:
                commands: ["proxy-reward {player} {site}"]
            """;

    @Test
    void emptySecretFallsBackToProxyRewards(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("config.yml"), CONFIG);
        // A directory in the way makes writing the generated secret fail, so it stays empty.
        Files.createDirectory(folder.resolve("config.yml.new"));
        Recorder platform = new Recorder();
        Sender sender = new Sender();
        ProxyRuntime runtime = new ProxyRuntime(platform, folder, "1.0.0", sender, false);

        runtime.start();
        try {
            assertTrue(runtime.config().proxySecret().isEmpty(), runtime.config().proxySecret());

            String warning = platform.notes.stream()
                    .filter(note -> note.contains("execute is SERVER"))
                    .findFirst()
                    .orElseThrow();
            assertTrue(warning.contains("no vote is lost"), warning);
            assertTrue(warning.contains(folder.resolve("config.yml").toString()), warning);
            assertTrue(platform.notes.stream().anyMatch(note -> note.contains("nothing is forwarded")),
                    platform.notes.toString());

            platform.online.add("Notch");
            runtime.sink().accept("Notch", "some-list.com", true, Instant.now());

            assertEquals(List.of("proxy-reward Notch some-list.com"), platform.commands);
            assertTrue(sender.calls.isEmpty(), sender.calls.toString());
        } finally {
            runtime.stop();
        }
    }

    @Test
    void leavesVoteToTheBackendsOnlyWhileForwarding(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("config.yml"), CONFIG + "proxy:\n  secret: \"" + SECRET + "\"\n");
        Recorder platform = new Recorder();
        ProxyRuntime runtime = new ProxyRuntime(platform, folder, "1.0.0", new Sender(), false);
        List<Boolean> changes = new ArrayList<>();

        runtime.start();
        try {
            runtime.onModeChange(() -> changes.add(runtime.ownsVoteCommand()));
            assertEquals(false, runtime.ownsVoteCommand());

            Files.writeString(folder.resolve("config.yml"),
                    CONFIG.replace("execute: SERVER", "execute: PROXY"));
            assertTrue(runtime.reload());

            assertEquals(List.of(true), changes);
        } finally {
            runtime.stop();
        }
    }

    @Test
    void anAckAfterAReloadStillFindsItsVote(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("config.yml"), CONFIG + "proxy:\n  secret: \"" + SECRET + "\"\n");
        Sender sender = new Sender();
        ProxyRuntime runtime = new ProxyRuntime(new Recorder(), folder, "1.0.0", sender, false);

        runtime.start();
        try {
            runtime.sink().accept("Notch", "some-list.com", true, Instant.now());
            assertEquals(1, sender.votes.size());

            assertTrue(runtime.reload());
            assertEquals(0, runtime.queued("Notch"), "a reload must not put a sent vote back");

            runtime.acknowledge(ack(sender.votes.get(0)));
        } finally {
            runtime.stop();
        }
        assertEquals(0, runtime.queued("Notch"), "the acked vote must not wait on the proxy");
    }

    @Test
    void aVoteSentAgainAfterAProxyRestartKeepsItsNonce(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("config.yml"), CONFIG + "proxy:\n  secret: \"" + SECRET + "\"\n");
        Sender sender = new Sender();
        ProxyRuntime first = new ProxyRuntime(new Recorder(), folder, "1.0.0", sender, false);
        first.start();
        first.sink().accept("Notch", "some-list.com", true, Instant.now());
        first.stop();
        assertEquals(1, first.queued("Notch"));

        ProxyRuntime second = new ProxyRuntime(new Recorder(), folder, "1.0.0", sender, false);
        second.start();
        try {
            second.joinedBackend("Notch");
            assertEquals(2, sender.votes.size());
            long now = System.currentTimeMillis();
            ProxyVoteMessage before = ProxyVoteMessage.decode(sender.votes.get(0), SECRET, now);
            ProxyVoteMessage after = ProxyVoteMessage.decode(sender.votes.get(1), SECRET, now);
            assertEquals(before.nonce(), after.nonce());
            assertEquals(before.count(), after.count());

            second.acknowledge(ack(sender.votes.get(1)));
        } finally {
            second.stop();
        }
        assertEquals(0, second.queued("Notch"));
    }

    private static byte[] ack(byte[] vote) {
        return ProxyVoteMessage.decode(vote, SECRET, System.currentTimeMillis()).acknowledgement(SECRET, 1, 1);
    }

    private static final class Sender implements ForwardSender {

        final List<String> calls = new ArrayList<>();
        final List<byte[]> votes = new ArrayList<>();

        @Override
        public boolean send(String player, String channel, byte[] payload) {
            calls.add(player + " on " + channel);
            if (!ProxyVoteMessage.isSync(payload)) {
                votes.add(payload);
            }
            return true;
        }

        @Override
        public boolean connected(String player) {
            return true;
        }
    }

    private static final class Recorder implements Platform {

        final List<String> commands = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
        final List<String> online = new ArrayList<>();

        @Override
        public void runConsoleCommand(String command) {
            commands.add(command);
        }

        @Override
        public void sendMessage(String player, String message) {
        }

        @Override
        public void broadcast(String message) {
        }

        @Override
        public void playSound(String player, String sound) {
        }

        @Override
        public boolean isOnline(String player) {
            return online.contains(player);
        }

        @Override
        public void sync(Runnable task) {
            task.run();
        }

        @Override
        public void async(Runnable task) {
            task.run();
        }

        @Override
        public Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds) {
            return () -> {
            };
        }

        @Override
        public void info(String message) {
            notes.add(message);
        }

        @Override
        public void warn(String message, Throwable error) {
            notes.add(message);
        }
    }
}
