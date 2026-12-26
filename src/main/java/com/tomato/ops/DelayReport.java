package com.tomato.ops;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record DelayReport(
        @JsonProperty("order_id") UUID orderId,
        String status,
        boolean late,
        DelayReason reason,
        @JsonProperty("minutes_over") long minutesOver,
        String explanation
) {
}
