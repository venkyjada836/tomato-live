package com.tomato.rider;

import java.util.UUID;

public record NearbyRider(UUID riderId, double distanceKm) {
}
