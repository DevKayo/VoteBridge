package dev.devkayo.votebridge.common.proxy;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class Signer {

    private static final String ALGORITHM = "HmacSHA256";

    private Signer() {
    }

    static byte[] sign(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
            return mac.doFinal(body);
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("HmacSHA256 is not available", error);
        }
    }

    static boolean valid(byte[] body, byte[] signature, String secret) {
        return MessageDigest.isEqual(signature, sign(body, secret));
    }
}
