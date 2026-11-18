package pl.ekim.fm1_flasher;

import java.nio.charset.StandardCharsets;
import java.io.InputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public class SignedEnvelopeTest {
    private static final String PIN = "c4f43ebeee874265382950bafc11698c140d5246c25b1c413a8894f4ca8d44a2";

    @Test public void checksPythonPublisherSignatureAndRejectsMalformedEnvelopes() throws Exception {
        String json;
        try (InputStream stream = getClass().getResourceAsStream("/signed-repository/entry.json")) {
            json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        byte[] entry = json.getBytes(StandardCharsets.UTF_8);
        assertTrue(new String(SignedEnvelope.verify(entry, PIN), StandardCharsets.UTF_8).contains("\"sequence\":17"));
        assertThrows(IllegalArgumentException.class, () -> SignedEnvelope.verify(entry, ""));
        for (String malformed : new String[]{
                json.replaceFirst("\\{", "{\"format\":\"fm1-repository-v1\","),
                json.replace("eyJmb3JtYXQi", "fyJmb3JtYXQi"),
                json + "null"
        }) {
            assertThrows(Exception.class, () -> SignedEnvelope.verify(malformed.getBytes(StandardCharsets.UTF_8), PIN));
        }
    }
}
