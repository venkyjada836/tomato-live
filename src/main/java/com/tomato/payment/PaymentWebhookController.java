package com.tomato.payment;

import com.tomato.common.Errors;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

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

    /** The body is taken as raw bytes because the signature covers exactly those bytes. */
    @PostMapping("/webhook")
    public Map<String, Object> handleWebhook(
            @RequestHeader(value = "X-Signature", required = false) String signature,
            @RequestBody byte[] rawBody
    ) {
        if (!signatureVerifier.isValid(signature, rawBody)) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Invalid webhook signature");
        }

        PaymentWebhookRequest request;
        try {
            request = jsonMapper.readValue(rawBody, PaymentWebhookRequest.class);
        } catch (Exception exception) {
            throw Errors.badRequest("Malformed webhook body");
        }
        return Map.of("received", true, "result", paymentService.process(request));
    }
}
