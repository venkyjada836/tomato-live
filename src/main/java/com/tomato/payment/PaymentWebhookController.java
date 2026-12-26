
package com.tomato.payment;

import tools.jackson.databind.json.JsonMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {

    private final PaymentService paymentService;
    private final WebhookSignatureVerifier signatureVerifier;
    private final JsonMapper jsonMapper;

    public PaymentWebhookController(
            PaymentService paymentService,
            WebhookSignatureVerifier signatureVerifier,
            JsonMapper jsonMapper
    ) {
        this.paymentService = paymentService;
        this.signatureVerifier = signatureVerifier;
        this.jsonMapper = jsonMapper;
    }

    @PostMapping("/webhook")
    public ResponseEntity<String> handleWebhook(
            @RequestHeader(value = "X-Signature", required = false)
            String signature,
            @RequestBody String rawBody
    ) {

        if (!signatureVerifier.isValid(signature, rawBody)) {
            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body("Invalid webhook signature");
        }

        final PaymentWebhookRequest request;

        try {
            request = jsonMapper.readValue(
                    rawBody,
                    PaymentWebhookRequest.class
            );
        } catch (Exception exception) {
            return ResponseEntity
                    .badRequest()
                    .body("Invalid webhook request");
        }

        try {
            paymentService.processSuccessfulPayment(request);

            return ResponseEntity.ok(
                    "Payment webhook processed"
            );

        } catch (IllegalArgumentException exception) {
            return ResponseEntity
                    .badRequest()
                    .body(exception.getMessage());
        }
    }
}
