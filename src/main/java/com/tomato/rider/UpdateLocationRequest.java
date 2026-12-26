package com.tomato.rider;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** Redis GEO stores latitudes up to about 85 degrees, hence the limit. */
public record UpdateLocationRequest(
        @NotNull(message = "Latitude is required")
        @DecimalMin(value = "-85.0", message = "Latitude must be at least -85")
        @DecimalMax(value = "85.0", message = "Latitude must not exceed 85")
        @JsonAlias("lat")
        Double latitude,

        @NotNull(message = "Longitude is required")
        @DecimalMin(value = "-180.0", message = "Longitude must be at least -180")
        @DecimalMax(value = "180.0", message = "Longitude must not exceed 180")
        @JsonAlias({"lng", "lon"})
        Double longitude
) {
}
