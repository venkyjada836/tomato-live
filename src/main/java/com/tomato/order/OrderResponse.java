package com.tomato.order;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        UUID customerId,
        UUID restaurantId,
        String status,
        String paymentStatus,
        BigDecimal total,
        Double deliveryLatitude,
        Double deliveryLongitude,
        OffsetDateTime createdAt
) {
    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getCustomerId(),
                order.getRestaurantId(),
                order.getStatus(),
                order.getPaymentStatus(),
                order.getTotal(),
                order.getDeliveryLatitude(),
                order.getDeliveryLongitude(),
                order.getCreatedAt()
        );
    }
}
