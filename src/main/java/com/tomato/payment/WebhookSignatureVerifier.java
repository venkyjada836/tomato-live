
package com.tomato.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

@Component
public class WebhookSignatureVerifier {

    @Value("${app.payment.webhook-secret}")
    private String webhookSecret;

    private static final long MAX_TIMESTAMP_DIFFERENCE_SECONDS = 300;

    public boolean isValid(String signatureHeader, String rawBody) {
        return isValid(signatureHeader,
                rawBody == null ? null : rawBody.getBytes(StandardCharsets.UTF_8));
    }

    public boolean isValid(String signatureHeader, byte[] rawBody) {

        try {
            if (signatureHeader == null || rawBody == null) {
                return false;
            }

            String timestamp = null;
            String receivedSignature = null;

            for (String part : signatureHeader.split(",")) {
                String[] pair = part.trim().split("=", 2);

                if (pair.length != 2) {
                    return false;
                }

                if (pair[0].equals("t")) {
                    timestamp = pair[1];
                } else if (pair[0].equals("v1")) {
                    receivedSignature = pair[1];
                }
            }

            if (timestamp == null || receivedSignature == null) {
                return false;
            }

            long eventTime = Long.parseLong(timestamp);
            long currentTime = Instant.now().getEpochSecond();

            if (Math.abs(currentTime - eventTime)
                    > MAX_TIMESTAMP_DIFFERENCE_SECONDS) {
                return false;
            }

            Mac mac = Mac.getInstance("HmacSHA256");

            SecretKeySpec secretKey = new SecretKeySpec(
                    webhookSecret.getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256"
            );

            mac.init(secretKey);

            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            byte[] expectedSignature = mac.doFinal(rawBody);

            byte[] actualSignature =
                    java.util.HexFormat.of().parseHex(receivedSignature);

            return MessageDigest.isEqual(
                    expectedSignature,
                    actualSignature
            );

        } catch (Exception exception) {
            return false;
        }
    }
}
