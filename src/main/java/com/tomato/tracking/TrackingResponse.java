package com.tomato.tracking;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One tracking event. "rider" is null until a rider accepts, or when they have gone silent. */
public record TrackingResponse(
        UUID orderId,
        String status,
        RiderPoint rider,
        Double deliveryLatitude,
        Double deliveryLongitude,
        @JsonProperty("eta_minutes") Integer etaMinutes,
        @JsonProperty("eta_seconds") Integer etaSeconds,
        OffsetDateTime updatedAt
) {
    public record RiderPoint(
            UUID id,
            double lat,
            double lng,
            @JsonProperty("seen_at") OffsetDateTime seenAt
    ) {
    }
}
