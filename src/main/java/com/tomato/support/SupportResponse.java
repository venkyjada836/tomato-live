package com.tomato.support;

import java.util.UUID;

public record SupportResponse(
        UUID orderId,
        String orderStatus,
        String answer
) {
}