
package com.tomato.rider;

import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Service
public class RiderLocationService {

    private static final String RIDER_LOCATIONS_KEY = "riders:locations";

    private final RiderRepository riderRepository;
    private final StringRedisTemplate redisTemplate;

    public RiderLocationService(
            RiderRepository riderRepository,
            StringRedisTemplate redisTemplate
    ) {
        this.riderRepository = riderRepository;
        this.redisTemplate = redisTemplate;
    }

    @Transactional
    public void updateLocation(
            UUID riderId,
            Double latitude,
            Double longitude
    ) {
        Rider rider = riderRepository.findById(riderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Rider not found"));

        // Redis GEO expects longitude first, then latitude.
        Point location = new Point(longitude, latitude);

        redisTemplate.opsForGeo().add(
                RIDER_LOCATIONS_KEY,
                location,
                riderId.toString()
        );

        // Update the last-seen time in PostgreSQL.
        rider.setLastSeenAt(OffsetDateTime.now(ZoneOffset.UTC));

        riderRepository.save(rider);
    }
}
