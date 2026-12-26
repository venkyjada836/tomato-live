package com.tomato.auth;

import java.util.UUID;

/** profileId is the restaurant or rider id used in API paths; null for other roles. */
public record AuthResponse(
        String token,
        String tokenType,
        UUID userId,
        String name,
        String email,
        String role,
        UUID profileId
) {
}
