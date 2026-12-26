
package com.tomato.payment;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentWebhookRequest(
        String id,
        String type,
        Data data
) {
    public record Data(
            UUID order_id,
            BigDecimal amount
    ) {}
}
