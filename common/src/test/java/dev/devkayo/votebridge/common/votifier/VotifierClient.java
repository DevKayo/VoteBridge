package dev.devkayo.votebridge.common.votifier;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class VotifierClient implements AutoCloseable {

    private static final int READ_TIMEOUT_MILLIS = 3_000;
    private static final int GREETING_LIMIT = 64;

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final String greeting;

    VotifierClient(int port) throws IOException {
        socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(READ_TIMEOUT_MILLIS);
        in = socket.getInputStream();
        out = socket.getOutputStream();
        greeting = readGreeting();
    }

    String greeting() {
        return greeting;
    }

    String challenge() {
        String[] tokens = greeting.trim().split(" ");
        return tokens[tokens.length - 1];
    }

    void sendV2(String envelope) throws IOException {
        byte[] body = envelope.getBytes(StandardCharsets.UTF_8);
        sendV2Header(body.length);
        out.write(body);
        out.flush();
    }

    void sendV2Header(int length) throws IOException {
        out.write(new byte[] {0x73, 0x3A, (byte) (length >> 8), (byte) length});
        out.flush();
    }

    void sendRaw(byte[] bytes) throws IOException {
        out.write(bytes);
        out.flush();
    }

    void sendV1(PublicKey key, String block) throws IOException, GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        sendRaw(cipher.doFinal(block.getBytes(StandardCharsets.UTF_8)));
    }

    String response() throws IOException {
        socket.shutdownOutput();
        ByteArrayOutputStream collected = new ByteArrayOutputStream();
        byte[] chunk = new byte[256];
        while (true) {
            int read = in.read(chunk);
            if (read < 0) {
                return collected.toString(StandardCharsets.UTF_8);
            }
            collected.write(chunk, 0, read);
        }
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }

    private String readGreeting() throws IOException {
        StringBuilder line = new StringBuilder();
        for (int index = 0; index < GREETING_LIMIT; index++) {
            int symbol = in.read();
            if (symbol < 0) {
                break;
            }
            line.append((char) symbol);
            if (symbol == '\n') {
                break;
            }
        }
        return line.toString();
    }

    static String envelope(String payload, String token) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("payload", payload);
        fields.put("signature", sign(payload, token));
        return Json.write(fields);
    }

    static String sign(String payload, String token) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder()
                    .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
