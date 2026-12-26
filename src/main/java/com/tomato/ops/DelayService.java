package com.tomato.ops;

import com.tomato.common.Errors;
import com.tomato.order.OrderTimeline;
import com.tomato.rider.RiderLocationService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DelayService {

    private record Row(
            String status, OffsetDateTime paidAt, OffsetDateTime assignedAt, UUID activeRiderId) {
    }

    private final JdbcTemplate jdbc;
    private final OrderTimeline timeline;
    private final RiderLocationService riderLocations;

    public DelayService(
            JdbcTemplate jdbc,
            OrderTimeline timeline,
            RiderLocationService riderLocations
    ) {
        this.jdbc = jdbc;
        this.timeline = timeline;
        this.riderLocations = riderLocations;
    }

    public DelayReport report(UUID orderId) {
        Row order = jdbc.query("""
                SELECT o.status,
                       (SELECT p.created_at FROM payments p WHERE p.order_id = o.id) AS paid_at,
                       a.assigned_at,
                       CASE WHEN a.released_at IS NULL THEN a.rider_id END AS active_rider
                FROM orders o
                LEFT JOIN order_assignments a ON a.id = (
                    SELECT x.id FROM order_assignments x
                    WHERE x.order_id = o.id ORDER BY x.assigned_at DESC LIMIT 1)
                WHERE o.id = ?
                """, (rs, row) -> new Row(
                rs.getString("status"),
                rs.getObject("paid_at", OffsetDateTime.class),
                rs.getObject("assigned_at", OffsetDateTime.class),
                rs.getObject("active_rider", UUID.class)
        ), orderId).stream().findFirst()
                .orElseThrow(() -> Errors.notFound("Order not found"));

        Map<String, OffsetDateTime> at = timeline.load(orderId);
        boolean riderOffline = order.activeRiderId() != null
                && riderLocations.findOnline(order.activeRiderId()).isEmpty();
        DelayClassifier.Result result = DelayClassifier.classify(new DelayClassifier.Facts(
                order.status(), at.get("PLACED"), order.paidAt(), at.get("ACCEPTED"),
                at.get("READY"), order.assignedAt(), at.get("PICKED_UP"), at.get("DELIVERED"),
                riderOffline
        ), OffsetDateTime.now());

        boolean late = result.reason() != DelayReason.NONE
                && result.reason() != DelayReason.CANCELLED;
        return new DelayReport(orderId, order.status(), late, result.reason(),
                result.minutesOver(), result.reason().explanation());
    }

    /** Late orders among the oldest open ones. */
    public List<DelayReport> openDelays(int limit) {
        return jdbc.query("""
                SELECT id FROM orders WHERE status NOT IN ('DELIVERED', 'CANCELLED')
                ORDER BY created_at LIMIT ?
                """, (rs, row) -> rs.getObject("id", UUID.class), limit).stream()
                .map(this::report)
                .filter(DelayReport::late)
                .toList();
    }
}
