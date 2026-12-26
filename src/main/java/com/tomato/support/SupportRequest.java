package com.tomato.support;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record SupportRequest(

        @NotNull(message = "Order ID is required")
        UUID orderId,

        @NotBlank(message = "Question is required")
        String question

) {
}