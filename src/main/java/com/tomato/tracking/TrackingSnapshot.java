package com.tomato.tracking;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Everything about an order that the tracker needs, apart from the rider's position. */
public record TrackingSnapshot(
        UUID orderId,
        String status,
        UUID riderId,
        double restaurantLatitude,
        double restaurantLongitude,
        double deliveryLatitude,
        double deliveryLongitude,
        OffsetDateTime acceptedAt
) {
}
