package dev.devkayo.votebridge.common.votifier;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VotifierKeysTest {

    @Test
    void generatesOnceAndLoadsTheSamePairAgain(@TempDir Path folder) throws Exception {
        Path rsa = folder.resolve("rsa");
        VotifierKeys first = VotifierKeys.loadOrCreate(rsa);
        assertTrue(Files.exists(rsa.resolve("public.key")));
        assertTrue(Files.exists(rsa.resolve("private.key")));
        assertEquals(VotifierKeys.KEY_BITS / 8, first.blockBytes());

        VotifierKeys again = VotifierKeys.loadOrCreate(rsa);
        assertArrayEquals(first.publicKey().getEncoded(), again.publicKey().getEncoded());
        assertArrayEquals(first.privateKey().getEncoded(), again.privateKey().getEncoded());
    }

    @Test
    void acceptsAMigratedPairWithLineBreaks(@TempDir Path folder) throws Exception {
        Path rsa = folder.resolve("rsa");
        VotifierKeys written = VotifierKeys.loadOrCreate(rsa);
        for (String name : new String[] {"public.key", "private.key"}) {
            Path file = rsa.resolve(name);
            String base64 = Files.readString(file, StandardCharsets.UTF_8);
            Files.writeString(file, base64.replaceAll("(.{64})", "$1\n") + "\n");
        }
        assertArrayEquals(
                written.publicKey().getEncoded(),
                VotifierKeys.loadOrCreate(rsa).publicKey().getEncoded());
    }

    @Test
    void refusesToGenerateOverAnExistingFile(@TempDir Path folder) throws Exception {
        Path rsa = folder.resolve("rsa");
        Files.createDirectories(rsa);
        Files.writeString(rsa.resolve("public.key"), "not a key");
        assertThrows(GeneralSecurityException.class, () -> VotifierKeys.loadOrCreate(rsa));
    }

    @Test
    void privateKeyIsOwnerOnly(@TempDir Path folder) throws Exception {
        assumeTrue(Files.getFileStore(folder).supportsFileAttributeView(PosixFileAttributeView.class));
        Path rsa = folder.resolve("rsa");
        VotifierKeys.loadOrCreate(rsa);
        assertEquals("rw-------",
                PosixFilePermissions.toString(Files.getPosixFilePermissions(rsa.resolve("private.key"))));
    }
}
