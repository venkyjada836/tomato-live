package com.tomato.rider;

import java.util.UUID;

public record RiderPosition(UUID riderId, double latitude, double longitude, long seenAtMillis) {
}
