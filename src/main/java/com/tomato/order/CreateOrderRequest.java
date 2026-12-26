
package com.tomato.order;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;


import java.math.BigDecimal;
import java.util.UUID;

public record CreateOrderRequest(

        @NotNull(message = "Restaurant ID is required")
        UUID restaurantId,

        @NotNull(message = "Order total is required")
        @DecimalMin(value = "0.01", message = "Order total must be greater than zero")
        BigDecimal total,

        @NotNull(message = "Delivery latitude is required")
        Double deliveryLatitude,

        @NotNull(message = "Delivery longitude is required")
        Double deliveryLongitude

) {
}
