package com.tomato.rider;

import java.util.UUID;

public record RiderStatusResponse(
        UUID id,
        boolean online,
        int capacity,
        int activeOrders,
        Double latitude,
        Double longitude
) {
}
