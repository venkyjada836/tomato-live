package com.tomato.rider;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record RiderRegistrationRequest(

    @NotNull(message = "User ID is required")
    java.util.UUID userId,

    @Min(value = 1, message = "Capacity must be at least 1")
    @Max(value = 10, message = "Capacity cannot exceed 10")
    Integer capacity

) {}