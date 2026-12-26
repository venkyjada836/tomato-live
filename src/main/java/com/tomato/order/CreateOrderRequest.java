package com.tomato.order;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateOrderRequest(
        @NotNull(message = "Restaurant ID is required")
        @JsonAlias("restaurant_id")
        UUID restaurantId,

        @NotNull(message = "Order total is required")
        @DecimalMin(value = "0.01", message = "Order total must be greater than zero")
        @Digits(integer = 10, fraction = 2, message = "Order total must have at most 2 decimals")
        BigDecimal total,

        @NotNull(message = "Delivery latitude is required")
        @DecimalMin(value = "-85.0", message = "Latitude must be at least -85")
        @DecimalMax(value = "85.0", message = "Latitude must not exceed 85")
        @JsonAlias({"delivery_latitude", "delivery_lat", "lat"})
        Double deliveryLatitude,

        @NotNull(message = "Delivery longitude is required")
        @DecimalMin(value = "-180.0", message = "Longitude must be at least -180")
        @DecimalMax(value = "180.0", message = "Longitude must not exceed 180")
        @JsonAlias({"delivery_longitude", "delivery_lng", "lng"})
        Double deliveryLongitude,

        // Optional nested form: {"dropoff": {"lat": 12.97, "lng": 77.59}}
        @JsonAlias({"delivery", "delivery_location", "deliveryLocation"})
        Dropoff dropoff
) {
    public record Dropoff(
            @JsonAlias("latitude") Double lat,
            @JsonAlias({"longitude", "lon"}) Double lng
    ) {
    }

    public CreateOrderRequest {
        if (dropoff != null) {
            deliveryLatitude = deliveryLatitude == null ? dropoff.lat() : deliveryLatitude;
            deliveryLongitude = deliveryLongitude == null ? dropoff.lng() : deliveryLongitude;
        }
    }
}
