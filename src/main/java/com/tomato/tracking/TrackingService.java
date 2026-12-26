package com.tomato.tracking;

import com.tomato.common.Errors;
import com.tomato.order.Order;
import com.tomato.order.OrderAccess;
import com.tomato.order.OrderRepository;
import com.tomato.rider.RiderLocationService;
import com.tomato.rider.RiderPosition;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Service
public class TrackingService {

    private final OrderRepository orderRepository;
    private final OrderAccess orderAccess;
    private final RiderLocationService riderLocations;
    private final EtaCalculator etaCalculator;
    private final JdbcTemplate jdbc;

    public TrackingService(
            OrderRepository orderRepository,
            OrderAccess orderAccess,
            RiderLocationService riderLocations,
            EtaCalculator etaCalculator,
            JdbcTemplate jdbc
    ) {
        this.orderRepository = orderRepository;
        this.orderAccess = orderAccess;
        this.riderLocations = riderLocations;
        this.etaCalculator = etaCalculator;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public void requireAccess(UUID orderId, UUID userId, String role) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> Errors.notFound("Order not found"));
        orderAccess.requireView(order, userId, role);
    }

    public TrackingSnapshot loadSnapshot(UUID orderId) {
        return jdbc.query("""
                SELECT o.id, o.status, a.rider_id, s.latitude, s.longitude,
                       o.delivery_latitude, o.delivery_longitude,
                       (SELECT max(e.created_at) FROM order_events e
                         WHERE e.order_id = o.id AND e.status = 'ACCEPTED') AS accepted_at
                FROM orders o
                JOIN restaurants s ON s.id = o.restaurant_id
                LEFT JOIN order_assignments a ON a.order_id = o.id AND a.released_at IS NULL
                WHERE o.id = ?
                """, (rs, row) -> new TrackingSnapshot(
                rs.getObject("id", UUID.class),
                rs.getString("status"),
                rs.getObject("rider_id", UUID.class),
                rs.getDouble("latitude"),
                rs.getDouble("longitude"),
                rs.getDouble("delivery_latitude"),
                rs.getDouble("delivery_longitude"),
                rs.getObject("accepted_at", OffsetDateTime.class)
        ), orderId).stream().findFirst()
                .orElseThrow(() -> Errors.notFound("Order not found"));
    }

    public RiderPosition findPosition(TrackingSnapshot snapshot) {
        return snapshot.riderId() == null
                ? null
                : riderLocations.findOnline(snapshot.riderId()).orElse(null);
    }

    public TrackingResponse describe(TrackingSnapshot order, RiderPosition rider) {
        Integer etaSeconds = etaCalculator.estimateSeconds(order, rider, Instant.now());
        return new TrackingResponse(
                order.orderId(),
                order.status(),
                rider == null ? null : new TrackingResponse.RiderPoint(
                        rider.riderId(), rider.latitude(), rider.longitude(),
                        Instant.ofEpochMilli(rider.seenAtMillis()).atOffset(ZoneOffset.UTC)),
                order.deliveryLatitude(),
                order.deliveryLongitude(),
                etaSeconds == null ? null : (int) Math.ceil(etaSeconds / 60.0),
                etaSeconds,
                OffsetDateTime.now(ZoneOffset.UTC)
        );
    }
}
