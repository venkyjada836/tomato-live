package com.tomato.support;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.ops.DelayReason;

import java.util.List;
import java.util.UUID;

/**
 * status and delayReason always come from the database, never from the model.
 * source is "ai" or "rules".
 */
public record SupportResponse(
        @JsonProperty("order_id") UUID orderId,
        String status,
        String answer,
        @JsonProperty("delay_reason") DelayReason delayReason,
        @JsonProperty("tools_used") List<String> toolsUsed,
        String source
) {
}
