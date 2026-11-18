package pl.ekim.fm1_flasher;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Authenticates the exact wire bytes before the index parser sees them. */
final class SignedEnvelope {
    private static final Set<String> FIELDS = Set.of("format", "publicKey", "signature", "payload");
    private static final byte[] ED25519_PREFIX = {48, 42, 48, 5, 6, 3, 43, 101, 112, 3, 33, 0};

    static byte[] verify(byte[] envelope, String fingerprint) throws IOException, GeneralSecurityException {
        require(envelope.length <= 3 * 1024 * 1024);
        String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(envelope)).toString();
        Map<String, String> fields = new HashMap<>();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.setStrictness(Strictness.STRICT);
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                require(FIELDS.contains(name) && !fields.containsKey(name) && reader.peek() == JsonToken.STRING);
                fields.put(name, reader.nextString());
            }
            reader.endObject();
            require(reader.peek() == JsonToken.END_DOCUMENT);
        }
        require(fields.keySet().equals(FIELDS) && "fm1-repository-v1".equals(fields.get("format")));
        byte[] key = decode(fields.get("publicKey"), 44);
        require(key.length == 44 && Arrays.equals(Arrays.copyOf(key, 12), ED25519_PREFIX));
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(key);
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest) {
            hex.append(Character.forDigit((value & 255) >>> 4, 16)).append(Character.forDigit(value & 15, 16));
        }
        require(hex.toString().equals(fingerprint));
        byte[] signature = decode(fields.get("signature"), 64);
        require(signature.length == 64);
        byte[] payload = decode(fields.get("payload"), 2 * 1024 * 1024 + 1024);
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(key)));
        verifier.update(payload);
        require(verifier.verify(signature));
        return payload;
    }

    private static byte[] decode(String input, int limit) {
        require(input.length() <= ((limit + 2) / 3) * 4);
        byte[] bytes = Base64.getDecoder().decode(input);
        require(bytes.length <= limit && Base64.getEncoder().encodeToString(bytes).equals(input));
        return bytes;
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid signed firmware repository envelope");
    }
}
