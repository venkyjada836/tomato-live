package com.tomato.tracking;

import java.time.OffsetDateTime;
import java.util.UUID;

public record TrackingResponse(
        UUID orderId,
        String orderStatus,
        UUID riderId,
        Double riderLatitude,
        Double riderLongitude,
        Double deliveryLatitude,
        Double deliveryLongitude,
        Integer etaMinutes,
        OffsetDateTime updatedAt
) {
}
