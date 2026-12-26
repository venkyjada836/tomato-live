package com.tomato.rider;

import com.tomato.tracking.TrackingChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Rider pings live only in Redis: a GEO set for position and a sorted set for
 * the time of the last ping. PostgreSQL is not written on a ping.
 */
@Service
public class RiderLocationService {

    public static final long OFFLINE_AFTER_MILLIS = 60_000;

    private static final Logger log = LoggerFactory.getLogger(RiderLocationService.class);
    private static final String LOCATIONS_KEY = "riders:locations";
    private static final String LAST_SEEN_KEY = "riders:last_seen";

    // One script, so a ping cannot land between finding a silent rider and removing it.
    private static final DefaultRedisScript<Long> REMOVE_SILENT = new DefaultRedisScript<>("""
            local ids = redis.call('ZRANGEBYSCORE', KEYS[2], '-inf', ARGV[1], 'LIMIT', 0, 500)
            for _, id in ipairs(ids) do
              redis.call('ZREM', KEYS[1], id)
              redis.call('ZREM', KEYS[2], id)
            end
            return #ids
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final TrackingChannel trackingChannel;

    public RiderLocationService(
            StringRedisTemplate redisTemplate,
            TrackingChannel trackingChannel
    ) {
        this.redisTemplate = redisTemplate;
        this.trackingChannel = trackingChannel;
    }

    public void updateLocation(UUID riderId, double latitude, double longitude) {
        long now = System.currentTimeMillis();
        // Redis GEO expects longitude first, then latitude.
        redisTemplate.opsForGeo().add(
                LOCATIONS_KEY, new Point(longitude, latitude), riderId.toString());
        redisTemplate.opsForZSet().add(LAST_SEEN_KEY, riderId.toString(), now);
        trackingChannel.riderMoved(new RiderPosition(riderId, latitude, longitude, now));
    }

    /** Online riders within the radius, nearest first. */
    public List<NearbyRider> findOnlineNear(double latitude, double longitude, double radiusKm) {
        var results = redisTemplate.opsForGeo().radius(
                LOCATIONS_KEY,
                new Circle(
                        new Point(longitude, latitude),
                        new Distance(radiusKm, Metrics.KILOMETERS)
                ),
                RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs()
                        .includeDistance()
                        .sortAscending()
        );
        List<NearbyRider> online = new ArrayList<>();
        if (results == null || results.getContent().isEmpty()) {
            return online;
        }

        Object[] ids = results.getContent().stream()
                .map(result -> result.getContent().getName())
                .toArray();
        List<Double> lastSeen = redisTemplate.opsForZSet().score(LAST_SEEN_KEY, ids);
        long cutoff = System.currentTimeMillis() - OFFLINE_AFTER_MILLIS;
        int index = 0;
        for (var result : results.getContent()) {
            Double seen = lastSeen == null ? null : lastSeen.get(index);
            if (seen != null && seen > cutoff) {
                online.add(new NearbyRider(
                        UUID.fromString(result.getContent().getName()),
                        result.getDistance().getValue()
                ));
            }
            index++;
        }
        return online;
    }

    /** The current position, or empty when the rider has been silent for 60 seconds. */
    public Optional<RiderPosition> findOnline(UUID riderId) {
        Double seen = redisTemplate.opsForZSet().score(LAST_SEEN_KEY, riderId.toString());
        if (seen == null || seen <= System.currentTimeMillis() - OFFLINE_AFTER_MILLIS) {
            return Optional.empty();
        }
        List<Point> positions = redisTemplate.opsForGeo()
                .position(LOCATIONS_KEY, riderId.toString());
        if (positions == null || positions.isEmpty() || positions.get(0) == null) {
            return Optional.empty();
        }
        Point point = positions.get(0);
        return Optional.of(new RiderPosition(
                riderId, point.getY(), point.getX(), seen.longValue()));
    }

    /** Reads already ignore silent riders; this keeps the two Redis sets small. */
    @Scheduled(fixedDelay = 5000)
    public void removeSilentRiders() {
        Long removed = redisTemplate.execute(
                REMOVE_SILENT,
                List.of(LOCATIONS_KEY, LAST_SEEN_KEY),
                String.valueOf(System.currentTimeMillis() - OFFLINE_AFTER_MILLIS)
        );
        if (removed != null && removed > 0) {
            log.info("{} riders went offline", removed);
        }
    }
}
