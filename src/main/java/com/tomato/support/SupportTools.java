package com.tomato.support;

import com.tomato.ops.DelayReport;
import com.tomato.ops.DelayService;
import com.tomato.order.OrderTimeline;
import com.tomato.rider.RiderPosition;
import com.tomato.tracking.TrackingResponse;
import com.tomato.tracking.TrackingService;
import com.tomato.tracking.TrackingSnapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The only way support answers get facts. The order id is fixed by the server
 * after the ownership check, so a question cannot steer a tool to another order.
 */
@Component
public class SupportTools {

    public static final String ORDER_STATUS = "get_order_status";
    public static final String LIVE_TRACKING = "get_live_tracking";
    public static final String DELAY_REASON = "get_delay_reason";

    public static final Map<String, String> DESCRIPTIONS = Map.of(
            ORDER_STATUS, "Current order status, payment status, and when each step happened.",
            LIVE_TRACKING, "Whether a rider is assigned and visible, and the ETA in minutes.",
            DELAY_REASON, "Whether the order is late, the reason, and by how many minutes."
    );

    private final TrackingService trackingService;
    private final DelayService delayService;
    private final OrderTimeline timeline;
    private final JdbcTemplate jdbc;

    public SupportTools(
            TrackingService trackingService,
            DelayService delayService,
            OrderTimeline timeline,
            JdbcTemplate jdbc
    ) {
        this.trackingService = trackingService;
        this.delayService = delayService;
        this.timeline = timeline;
        this.jdbc = jdbc;
    }

    /** Runs a tool and notes its name in "used". */
    public Map<String, Object> call(String name, UUID orderId, List<String> used) {
        Map<String, Object> result = switch (name) {
            case ORDER_STATUS -> orderStatus(orderId);
            case LIVE_TRACKING -> liveTracking(orderId);
            case DELAY_REASON -> delayReason(orderId);
            default -> null;
        };
        if (result == null) {
            return Map.of("error", "Unknown tool");
        }
        if (!used.contains(name)) {
            used.add(name);
        }
        return result;
    }

    private Map<String, Object> orderStatus(UUID orderId) {
        Map<String, String> steps = new LinkedHashMap<>();
        timeline.load(orderId).forEach((status, at) -> steps.put(status, at.toString()));
        return Map.of(
                "status", trackingService.loadSnapshot(orderId).status(),
                "payment_status", jdbc.queryForObject(
                        "SELECT payment_status FROM orders WHERE id = ?", String.class, orderId),
                "timeline", steps
        );
    }

    private Map<String, Object> liveTracking(UUID orderId) {
        TrackingSnapshot snapshot = trackingService.loadSnapshot(orderId);
        RiderPosition position = trackingService.findPosition(snapshot);
        TrackingResponse live = trackingService.describe(snapshot, position);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rider_assigned", snapshot.riderId() != null);
        result.put("rider_visible", position != null);
        result.put("eta_minutes", live.etaMinutes());
        return result;
    }

    private Map<String, Object> delayReason(UUID orderId) {
        DelayReport report = delayService.report(orderId);
        return Map.of(
                "late", report.late(),
                "reason", report.reason().name(),
                "minutes_over", report.minutesOver(),
                "explanation", report.explanation()
        );
    }
}
