package com.tomato.dispatch;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * All dispatch SQL. Plain SQL is used here because the row locks are the point.
 *
 * Lock order, everywhere: order, then rider, then offer.
 */
@Repository
public class DispatchRepository {

    public record OrderForDispatch(
            UUID id, UUID restaurantId, String status,
            double restaurantLat, double restaurantLng,
            double deliveryLat, double deliveryLng) {
    }

    public record Candidate(
            UUID riderId, int capacity, int active, int pendingOffers,
            OffsetDateTime lastOfferedAt, boolean onSameRoute) {

        boolean hasRoom() {
            return active + pendingOffers < capacity;
        }
    }

    public record RiderLoad(int capacity, int active, int pendingOffers) {
        boolean hasRoom() {
            return active + pendingOffers < capacity;
        }
    }

    public record LockedOffer(UUID riderId, String status, boolean expired) {
    }

    private static final String LOAD_COLUMNS = """
            r.capacity,
            (SELECT count(*) FROM order_assignments a
              WHERE a.rider_id = r.id AND a.released_at IS NULL) AS active,
            (SELECT count(*) FROM rider_offers p
              WHERE p.rider_id = r.id AND p.status = 'PENDING') AS pending
            """;

    private final JdbcTemplate jdbc;

    public DispatchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---- jobs (the outbox behind the queue)

    public void createJob(UUID orderId) {
        // The queue message goes out right after commit; this is only the fallback time.
        jdbc.update("""
                INSERT INTO dispatch_jobs(id, order_id, status, next_attempt_at)
                VALUES (?, ?, 'PENDING', now() + interval '3 seconds')
                ON CONFLICT (order_id) DO NOTHING
                """, UUID.randomUUID(), orderId);
    }

    public void finishJob(UUID orderId, String status) {
        jdbc.update("""
                UPDATE dispatch_jobs SET status = ?, updated_at = now() WHERE order_id = ?
                """, status, orderId);
    }

    public void scheduleNextAttempt(UUID orderId, int seconds) {
        jdbc.update("""
                UPDATE dispatch_jobs
                SET attempts = attempts + 1, updated_at = now(),
                    next_attempt_at = now() + make_interval(secs => ?)
                WHERE order_id = ? AND status = 'PENDING'
                """, seconds, orderId);
    }

    /** Takes jobs whose retry time has come. Instances never take the same job together. */
    public List<UUID> claimDueJobs() {
        return jdbc.query("""
                UPDATE dispatch_jobs SET next_attempt_at = now() + interval '10 seconds'
                WHERE id IN (
                    SELECT id FROM dispatch_jobs
                    WHERE status = 'PENDING' AND next_attempt_at <= now()
                    ORDER BY next_attempt_at LIMIT 500
                    FOR UPDATE SKIP LOCKED)
                RETURNING order_id
                """, (rs, row) -> rs.getObject("order_id", UUID.class));
    }

    /** Orders within about 5 km that still need a rider. Used for surge. */
    public int countWaitingNear(double lat, double lng) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM dispatch_jobs j
                JOIN orders o ON o.id = j.order_id
                JOIN restaurants s ON s.id = o.restaurant_id
                WHERE j.status = 'PENDING'
                  AND NOT EXISTS (SELECT 1 FROM rider_offers p
                                  WHERE p.order_id = o.id AND p.status = 'PENDING')
                  AND s.latitude BETWEEN ? AND ? AND s.longitude BETWEEN ? AND ?
                """, Integer.class,
                lat - 0.045, lat + 0.045, lng - 0.045, lng + 0.045);
        return count == null ? 0 : count;
    }

    // ---- orders and riders

    public Optional<OrderForDispatch> lockOrder(UUID orderId) {
        return jdbc.query("""
                SELECT o.id, o.restaurant_id, o.status, s.latitude, s.longitude,
                       o.delivery_latitude, o.delivery_longitude
                FROM orders o JOIN restaurants s ON s.id = o.restaurant_id
                WHERE o.id = ? FOR UPDATE OF o
                """, (rs, row) -> new OrderForDispatch(
                rs.getObject("id", UUID.class),
                rs.getObject("restaurant_id", UUID.class),
                rs.getString("status"),
                rs.getDouble("latitude"),
                rs.getDouble("longitude"),
                rs.getDouble("delivery_latitude"),
                rs.getDouble("delivery_longitude")
        ), orderId).stream().findFirst();
    }

    public boolean isAssigned(UUID orderId) {
        return !jdbc.query("""
                SELECT 1 FROM order_assignments WHERE order_id = ? AND released_at IS NULL
                """, (rs, row) -> 1, orderId).isEmpty();
    }

    public boolean hasPendingOffer(UUID orderId) {
        return !jdbc.query("""
                SELECT 1 FROM rider_offers WHERE order_id = ? AND status = 'PENDING'
                """, (rs, row) -> 1, orderId).isEmpty();
    }

    /**
     * onSameRoute: the rider still has to collect an order from this restaurant
     * whose drop-off is within about 1.5 km of this one.
     */
    public List<Candidate> findCandidates(OrderForDispatch order, List<UUID> riderIds) {
        String ids = riderIds.stream().map(UUID::toString)
                .collect(Collectors.joining(",", "{", "}"));
        return jdbc.query("SELECT r.id, " + LOAD_COLUMNS + """
                , (SELECT max(p.offered_at) FROM rider_offers p
                    WHERE p.rider_id = r.id AND p.order_id = ?) AS last_offered,
                EXISTS (SELECT 1 FROM order_assignments a JOIN orders o ON o.id = a.order_id
                         WHERE a.rider_id = r.id AND a.released_at IS NULL
                           AND o.status = 'READY' AND o.restaurant_id = ?
                           AND abs(o.delivery_latitude - ?) < 0.0135
                           AND abs(o.delivery_longitude - ?) * cos(radians(?)) < 0.0135
                       ) AS same_route
                FROM riders r
                WHERE r.available AND r.id = ANY(CAST(? AS uuid[]))
                """, (rs, row) -> new Candidate(
                rs.getObject("id", UUID.class),
                rs.getInt("capacity"),
                rs.getInt("active"),
                rs.getInt("pending"),
                rs.getObject("last_offered", OffsetDateTime.class),
                rs.getBoolean("same_route")
        ), order.id(), order.restaurantId(), order.deliveryLat(),
                order.deliveryLng(), order.deliveryLat(), ids);
    }

    /**
     * Locks the rider and then reads their load, so the counts cannot change until
     * commit. With wait = false a rider locked by someone else gives an empty result.
     */
    public Optional<RiderLoad> lockRider(UUID riderId, boolean wait) {
        boolean locked = !jdbc.query(
                "SELECT 1 FROM riders WHERE id = ? AND available FOR UPDATE"
                        + (wait ? "" : " SKIP LOCKED"),
                (rs, row) -> 1, riderId).isEmpty();
        // A second statement, because counts read while waiting for the lock may be old.
        return locked ? Optional.of(riderLoad(riderId)) : Optional.empty();
    }

    public RiderLoad riderLoad(UUID riderId) {
        return jdbc.queryForObject(
                "SELECT " + LOAD_COLUMNS + " FROM riders r WHERE r.id = ?",
                (rs, row) -> new RiderLoad(
                        rs.getInt("capacity"), rs.getInt("active"), rs.getInt("pending")),
                riderId);
    }

    // ---- offers

    public void createOffer(UUID orderId, UUID riderId, int timeoutSeconds) {
        jdbc.update("""
                INSERT INTO rider_offers(id, order_id, rider_id, status, offered_at, expires_at)
                VALUES (?, ?, ?, 'PENDING', clock_timestamp(),
                        clock_timestamp() + make_interval(secs => ?))
                """, UUID.randomUUID(), orderId, riderId, timeoutSeconds);
    }

    public List<RiderOfferResponse> findOpenOffers(UUID riderId) {
        return jdbc.query("""
                SELECT id, order_id, expires_at FROM rider_offers
                WHERE rider_id = ? AND status = 'PENDING' AND expires_at > now()
                ORDER BY offered_at
                """, (rs, row) -> new RiderOfferResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("order_id", UUID.class),
                rs.getObject("expires_at", OffsetDateTime.class)
        ), riderId);
    }

    public Optional<UUID> findOfferOrderId(UUID offerId) {
        return jdbc.query("SELECT order_id FROM rider_offers WHERE id = ?",
                (rs, row) -> rs.getObject("order_id", UUID.class), offerId
        ).stream().findFirst();
    }

    public Optional<LockedOffer> lockOffer(UUID offerId) {
        return jdbc.query("""
                SELECT rider_id, status, expires_at <= clock_timestamp() AS expired
                FROM rider_offers WHERE id = ? FOR UPDATE
                """, (rs, row) -> new LockedOffer(
                rs.getObject("rider_id", UUID.class),
                rs.getString("status"),
                rs.getBoolean("expired")
        ), offerId).stream().findFirst();
    }

    public void closeOffer(UUID offerId, String status) {
        jdbc.update("""
                UPDATE rider_offers SET status = ?, responded_at = now() WHERE id = ?
                """, status, offerId);
    }

    /** One statement: an offer accepted a moment earlier is no longer PENDING and is left alone. */
    public List<UUID> expireOffers() {
        return jdbc.query("""
                UPDATE rider_offers SET status = 'EXPIRED', responded_at = now()
                WHERE status = 'PENDING' AND expires_at <= now()
                RETURNING order_id
                """, (rs, row) -> rs.getObject("order_id", UUID.class));
    }

    public void createAssignment(UUID orderId, UUID riderId) {
        jdbc.update("""
                INSERT INTO order_assignments(id, order_id, rider_id, assigned_at)
                VALUES (?, ?, ?, clock_timestamp())
                """, UUID.randomUUID(), orderId, riderId);
        finishJob(orderId, "ASSIGNED");
    }

    public void cancelOrder(UUID orderId) {
        jdbc.update("""
                UPDATE rider_offers SET status = 'CANCELLED', responded_at = now()
                WHERE order_id = ? AND status = 'PENDING'
                """, orderId);
        finishJob(orderId, "CANCELLED");
    }
}
