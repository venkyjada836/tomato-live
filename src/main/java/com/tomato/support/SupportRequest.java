package com.tomato.support;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** Without an order id, the question is about the customer's latest order. */
public record SupportRequest(
        @JsonAlias("order_id")
        UUID orderId,

        @NotBlank(message = "Question is required")
        @Size(max = 1000, message = "Question cannot exceed 1000 characters")
        @JsonAlias({"message", "query"})
        String question
) {
}
