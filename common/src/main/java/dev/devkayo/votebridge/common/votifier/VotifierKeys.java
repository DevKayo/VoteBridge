package dev.devkayo.votebridge.common.votifier;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** The Votifier v1 RSA pair, stored in the same file format as NuVotifier. */
public final class VotifierKeys {

    public static final int KEY_BITS = 2048;

    private static final String ALGORITHM = "RSA";
    private static final String PUBLIC_FILE = "public.key";
    private static final String PRIVATE_FILE = "private.key";

    private final Path folder;
    private final PublicKey publicKey;
    private final PrivateKey privateKey;

    private VotifierKeys(Path folder, PublicKey publicKey, PrivateKey privateKey) {
        this.folder = folder;
        this.publicKey = publicKey;
        this.privateKey = privateKey;
    }

    /**
     * Reads the pair from {@code folder}, or generates one if neither file exists.
     * A missing or broken file is an error rather than a reason to replace the pair.
     */
    public static VotifierKeys loadOrCreate(Path folder) throws IOException, GeneralSecurityException {
        Path publicFile = folder.resolve(PUBLIC_FILE);
        Path privateFile = folder.resolve(PRIVATE_FILE);
        if (Files.exists(publicFile) || Files.exists(privateFile)) {
            return load(folder, publicFile, privateFile);
        }
        Files.createDirectories(folder);
        KeyPairGenerator generator = KeyPairGenerator.getInstance(ALGORITHM);
        generator.initialize(KEY_BITS);
        KeyPair pair = generator.generateKeyPair();
        write(publicFile, pair.getPublic().getEncoded());
        createPrivate(folder, privateFile);
        write(privateFile, pair.getPrivate().getEncoded());
        return new VotifierKeys(folder, pair.getPublic(), pair.getPrivate());
    }

    private static VotifierKeys load(Path folder, Path publicFile, Path privateFile)
            throws IOException, GeneralSecurityException {
        KeyFactory factory = KeyFactory.getInstance(ALGORITHM);
        PublicKey publicKey = factory.generatePublic(new X509EncodedKeySpec(read(publicFile)));
        PrivateKey privateKey = factory.generatePrivate(new PKCS8EncodedKeySpec(read(privateFile)));
        return new VotifierKeys(folder, publicKey, privateKey);
    }

    private static byte[] read(Path file) throws IOException, GeneralSecurityException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        StringBuilder base64 = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char symbol = text.charAt(index);
            if (!Character.isWhitespace(symbol)) {
                base64.append(symbol);
            }
        }
        String body = base64.toString();
        if (body.startsWith("-----")) {
            body = body.replaceAll("-----[A-Z ]+-----", "");
        }
        try {
            return Base64.getDecoder().decode(body);
        } catch (IllegalArgumentException notBase64) {
            throw new InvalidKeySpecException(file + " is not a base64 encoded key");
        }
    }

    // Created owner-only before the key is written. Without POSIX support the folder ACL applies.
    private static void createPrivate(Path folder, Path file) throws IOException {
        if (Files.getFileStore(folder).supportsFileAttributeView(PosixFileAttributeView.class)) {
            Files.createFile(file, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rw-------")));
        }
    }

    private static void write(Path file, byte[] encoded) throws IOException {
        Files.writeString(file, Base64.getEncoder().encodeToString(encoded), StandardCharsets.UTF_8);
    }

    public Path publicKeyFile() {
        return folder.resolve(PUBLIC_FILE);
    }

    public PrivateKey privateKey() {
        return privateKey;
    }

    public PublicKey publicKey() {
        return publicKey;
    }

    /** Size of one encrypted v1 block; migrated keys may not be 2048 bits. */
    public int blockBytes() {
        return publicKey instanceof RSAPublicKey rsa ? (rsa.getModulus().bitLength() + 7) / 8 : 0;
    }
}
