package com.tomato.dispatch;

import java.time.OffsetDateTime;
import java.util.UUID;

public record RiderOfferResponse(
        UUID offer_id,
        UUID order_id,
        OffsetDateTime expires_at
) {
}
