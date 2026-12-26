package com.tomato.auth;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "Name is required")
        @Size(max = 100, message = "Name cannot exceed 100 characters")
        String name,

        @NotBlank(message = "Email is required")
        @Email(message = "Enter a valid email address")
        @Size(max = 150, message = "Email cannot exceed 150 characters")
        String email,

        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        String password,

        // Defaults to CUSTOMER. ADMIN cannot be self-registered.
        @Pattern(regexp = "CUSTOMER|RESTAURANT|RIDER",
                message = "Role must be CUSTOMER, RESTAURANT or RIDER")
        String role,

        // Required for a RESTAURANT.
        @DecimalMin(value = "-85.0", message = "Latitude must be at least -85")
        @DecimalMax(value = "85.0", message = "Latitude must not exceed 85")
        @JsonAlias("lat")
        Double latitude,

        @DecimalMin(value = "-180.0", message = "Longitude must be at least -180")
        @DecimalMax(value = "180.0", message = "Longitude must not exceed 180")
        @JsonAlias("lng")
        Double longitude,

        // Optional for a RIDER, 2 by default.
        @Min(value = 1, message = "Capacity must be at least 1")
        @Max(value = 10, message = "Capacity cannot exceed 10")
        Integer capacity
) {
}
