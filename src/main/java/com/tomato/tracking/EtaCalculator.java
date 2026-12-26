package com.tomato.tracking;

import org.springframework.stereotype.Component;

/**
 * Estimates remaining delivery time from the rider's latest GPS position.
 * This is a road-distance approximation, not a turn-by-turn navigation ETA.
 */
@Component
public class EtaCalculator {

    private static final double EARTH_RADIUS_KM = 6371.0088;
    private static final double ROAD_DISTANCE_FACTOR = 1.30;
    private static final double AVERAGE_SPEED_KMH = 25.0;

    public Integer estimateMinutes(
            Double riderLatitude,
            Double riderLongitude,
            Double deliveryLatitude,
            Double deliveryLongitude
    ) {
        if (riderLatitude == null || riderLongitude == null
                || deliveryLatitude == null || deliveryLongitude == null) {
            return null;
        }

        if (!validCoordinate(riderLatitude, riderLongitude)
                || !validCoordinate(deliveryLatitude, deliveryLongitude)) {
            return null;
        }

        double straightLineKm = haversineKm(
                riderLatitude, riderLongitude,
                deliveryLatitude, deliveryLongitude
        );

        if (straightLineKm < 0.05) {
            return 1;
        }

        double estimatedRoadKm = straightLineKm * ROAD_DISTANCE_FACTOR;
        return Math.max(1, (int) Math.ceil(
                estimatedRoadKm / AVERAGE_SPEED_KMH * 60.0
        ));
    }

    private boolean validCoordinate(double latitude, double longitude) {
        return Double.isFinite(latitude) && Double.isFinite(longitude)
                && latitude >= -90 && latitude <= 90
                && longitude >= -180 && longitude <= 180;
    }

    private double haversineKm(
            double lat1, double lon1, double lat2, double lon2
    ) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }
}
