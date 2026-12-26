package com.tomato.payment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class WebhookSignatureVerifierTest {

    private static final String SECRET = "unit-test-webhook-secret";
    private WebhookSignatureVerifier verifier;

    @BeforeEach
    void setUp() {
        verifier = new WebhookSignatureVerifier();
        ReflectionTestUtils.setField(verifier, "webhookSecret", SECRET);
    }

    @Test
    void acceptsValidCurrentSignature() throws Exception {
        String body = "{\\"event\\":\\"payment.succeeded\\"}";
        long timestamp = Instant.now().getEpochSecond();

        assertTrue(verifier.isValid(header(timestamp, body), body));
    }

    @Test
    void rejectsForgedSignature() throws Exception {
        String body = "{\\"event\\":\\"payment.succeeded\\"}";
        long timestamp = Instant.now().getEpochSecond();

        assertFalse(verifier.isValid("t=" + timestamp + ",v1=" + "00".repeat(32), body));
    }

    @Test
    void rejectsExpiredTimestamp() throws Exception {
        String body = "{\\"event\\":\\"payment.succeeded\\"}";
        long timestamp = Instant.now().getEpochSecond() - 301;

        assertFalse(verifier.isValid(header(timestamp, body), body));
    }

    @Test
    void rejectsMissingOrMalformedHeaders() {
        assertFalse(verifier.isValid(null, "{}"));
        assertFalse(verifier.isValid("not-a-signature", "{}"));
        assertFalse(verifier.isValid("t=abc,v1=abcd", "{}"));
    }

    private String header(long timestamp, String body) throws Exception {
        String payload = timestamp + "." + body;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(
                mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        return "t=" + timestamp + ",v1=" + signature;
    }
}
