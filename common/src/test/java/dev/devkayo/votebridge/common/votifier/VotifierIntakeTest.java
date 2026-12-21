package dev.devkayo.votebridge.common.votifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import dev.devkayo.votebridge.common.config.VotifierMode;
import dev.devkayo.votebridge.common.config.VotifierSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VotifierIntakeTest {

    private static final String NEWLINE = String.valueOf((char) 10);
    private static final String QUOTES = "\"\"";

    @Test
    void autoPrefersAnInstalledNuVotifier() {
        assertEquals(VotifierMode.NUVOTIFIER, VotifierIntake.resolve(VotifierMode.AUTO, true));
        assertEquals(VotifierMode.SELF, VotifierIntake.resolve(VotifierMode.AUTO, false));
    }

    @Test
    void anExplicitModeIsKept() {
        assertEquals(VotifierMode.SELF, VotifierIntake.resolve(VotifierMode.SELF, true));
        assertEquals(VotifierMode.NUVOTIFIER, VotifierIntake.resolve(VotifierMode.NUVOTIFIER, false));
        assertEquals(VotifierMode.OFF, VotifierIntake.resolve(VotifierMode.OFF, true));
    }

    @Test
    void selfModeBindsGeneratesAKeyAndAToken(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("config.yml"), "votifier:\n  mode: SELF\n  token: \"\"\n");
        TestPlatform platform = new TestPlatform();
        VotifierIntake intake = new VotifierIntake(platform, folder);
        int port = freePort();
        intake.start(new VotifierSettings(VotifierMode.SELF, "127.0.0.1", port, ""), false, false,
                RecordingSink::new);
        try {
            assertEquals(VotifierMode.SELF, intake.activeMode());
            assertTrue(Files.exists(folder.resolve("rsa").resolve("public.key")));
            assertTrue(intake.status().contains("Token: set in config.yml"), intake.status().toString());
            assertTrue(intake.status().contains("Listening: 127.0.0.1:" + port),
                    intake.status().toString());
            assertTrue(platform.notes().stream().noneMatch(note -> note.contains("token: \"")),
                    "the token itself must never be logged");
        } finally {
            intake.stop();
        }
    }

    @Test
    void aReloadWithTheSameSettingsKeepsTheListener(@TempDir Path folder) throws Exception {
        TestPlatform platform = new TestPlatform();
        VotifierIntake intake = new VotifierIntake(platform, folder);
        int port = freePort();
        VotifierSettings settings = new VotifierSettings(VotifierMode.SELF, "127.0.0.1", port, "token");
        intake.start(settings, false, false, RecordingSink::new);
        try {
            VotifierServer first = intake.server();
            assertNotNull(first);

            intake.restart(settings, false, false, RecordingSink::new);
            assertSame(first, intake.server());

            intake.restart(settings.withToken("another"), false, false, RecordingSink::new);
            VotifierServer second = intake.server();
            assertNotSame(first, second);
            assertNotNull(second);

            intake.restart(new VotifierSettings(VotifierMode.SELF, "127.0.0.1", port, "another", false),
                    false, false, RecordingSink::new);
            assertNotSame(second, intake.server());
            assertTrue(intake.status().stream().anyMatch(line -> line.contains("Votifier 1 switched off")),
                    intake.status().toString());

            intake.restart(VotifierSettings.defaults(), true, false, RecordingSink::new);
            assertEquals(VotifierMode.NUVOTIFIER, intake.activeMode());
            assertNull(intake.server());
        } finally {
            intake.stop();
        }
    }

    @Test
    void nuVotifierModeDoesNotBind(@TempDir Path folder) {
        TestPlatform platform = new TestPlatform();
        VotifierIntake intake = new VotifierIntake(platform, folder);
        intake.start(VotifierSettings.defaults(), true, false, RecordingSink::new);
        try {
            assertEquals(VotifierMode.NUVOTIFIER, intake.activeMode());
            assertTrue(intake.status().contains("Listening: no, this mode does not bind a port"),
                    intake.status().toString());
        } finally {
            intake.stop();
        }
    }

    @Test
    void takenPortIsReportedInLogAndStatus(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("config.yml"), "votifier:" + NEWLINE + "  token: " + QUOTES);
        TestPlatform platform = new TestPlatform();
        VotifierIntake intake = new VotifierIntake(platform, folder);
        try (ServerSocket taken = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            intake.start(new VotifierSettings(VotifierMode.SELF, "127.0.0.1", taken.getLocalPort(), ""),
                    false, false, RecordingSink::new);
            try {
                assertTrue(platform.notes().stream()
                                .anyMatch(note -> note.contains("could not bind port "
                                        + taken.getLocalPort())),
                        platform.notes().toString());
                assertTrue(intake.status().stream().anyMatch(line -> line.startsWith(
                                "Listening: no, port " + taken.getLocalPort()
                                        + " on 127.0.0.1 could not be bound")),
                        intake.status().toString());
            } finally {
                intake.stop();
            }
        }
    }

    @Test
    void failedBindWarningListsTheFixes(@TempDir Path folder)
            throws Exception {
        Files.writeString(folder.resolve("config.yml"), "votifier:" + NEWLINE + "  token: " + QUOTES);
        TestPlatform platform = new TestPlatform();
        VotifierIntake intake = new VotifierIntake(platform, folder);
        try (ServerSocket taken = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            intake.start(new VotifierSettings(VotifierMode.SELF, "127.0.0.1", taken.getLocalPort(), ""),
                    false, false, RecordingSink::new);
            try {
                String warning = platform.notes().stream()
                        .filter(note -> note.contains("could not bind"))
                        .findFirst()
                        .orElseThrow();

                assertTrue(warning.contains("port " + taken.getLocalPort()), warning);
                assertTrue(warning.contains("on 127.0.0.1"), warning);
                assertTrue(warning.contains("already listens there"), warning);
                assertTrue(warning.contains("the plugin keeps working"), warning);
                assertFalse(warning.contains("votifier.mode to NUVOTIFIER"), warning);
                assertTrue(warning.contains("votifier.port to a free port"), warning);
                assertTrue(warning.contains("server settings of your vote site"), warning);
                assertTrue(warning.contains("/vb reload"), warning);

                assertEquals(VotifierMode.SELF, intake.activeMode());
                assertTrue(intake.summaryLine().contains("not listening"), intake.summaryLine());
                assertTrue(intake.status().stream()
                                .anyMatch(line -> line.startsWith("Listening: no,")),
                        intake.status().toString());
                assertTrue(intake.status().contains("Token: set in config.yml"),
                        intake.status().toString());
            } finally {
                intake.stop();
            }
        }
    }

    @Test
    void reloadRetriesTheBind(@TempDir Path folder) throws Exception {
        Files.writeString(folder.resolve("config.yml"), "votifier:" + NEWLINE + "  token: " + QUOTES);
        TestPlatform platform = new TestPlatform();
        VotifierIntake intake = new VotifierIntake(platform, folder);
        int port;
        try (ServerSocket taken = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = taken.getLocalPort();
            intake.start(new VotifierSettings(VotifierMode.SELF, "127.0.0.1", port, ""),
                    false, false, RecordingSink::new);
            assertTrue(intake.summaryLine().contains("not listening"), intake.summaryLine());
        }
        try {
            intake.restart(new VotifierSettings(VotifierMode.SELF, "127.0.0.1", port, ""),
                    false, false, RecordingSink::new);

            assertTrue(intake.status().contains("Listening: 127.0.0.1:" + port),
                    intake.status().toString());
            assertTrue(intake.summaryLine().contains("the built in listener"), intake.summaryLine());
        } finally {
            intake.stop();
        }
    }

    @Test
    void namesAnUnresolvableHost(@TempDir Path folder)
            throws Exception {
        Files.writeString(folder.resolve("config.yml"), "votifier:" + NEWLINE + "  token: " + QUOTES);
        TestPlatform platform = new TestPlatform();
        VotifierIntake intake = new VotifierIntake(platform, folder);

        intake.start(new VotifierSettings(VotifierMode.SELF, "no-such-host.invalid", 8192, "t"),
                false, false, RecordingSink::new);
        try {
            String warning = platform.notes().stream()
                    .filter(note -> note.contains("could not bind"))
                    .findFirst()
                    .orElseThrow();

            assertTrue(warning.contains("votifier.host"), warning);
            assertTrue(warning.contains("use 0.0.0.0"), warning);
            assertTrue(!warning.contains("already listens there"), warning);
            assertTrue(intake.summaryLine().contains("not listening"), intake.summaryLine());
        } finally {
            intake.stop();
        }
    }

    private static int freePort() throws Exception {
        try (ServerSocket probe = new ServerSocket(0)) {
            return probe.getLocalPort();
        }
    }
}
