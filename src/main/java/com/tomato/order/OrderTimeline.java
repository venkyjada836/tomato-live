package com.tomato.order;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Records when an order reached each status. */
@Component
public class OrderTimeline {

    private final JdbcTemplate jdbc;

    public OrderTimeline(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(UUID orderId, String status, String actorRole) {
        jdbc.update(
                "INSERT INTO order_events(order_id, status, actor_role) VALUES (?, ?, ?)",
                orderId, status, actorRole
        );
    }

    public Map<String, OffsetDateTime> load(UUID orderId) {
        Map<String, OffsetDateTime> timeline = new LinkedHashMap<>();
        jdbc.query(
                "SELECT status, created_at FROM order_events WHERE order_id = ? ORDER BY id",
                (rs, row) -> timeline.put(
                        rs.getString("status"),
                        rs.getObject("created_at", OffsetDateTime.class)
                ),
                orderId
        );
        return timeline;
    }
}
