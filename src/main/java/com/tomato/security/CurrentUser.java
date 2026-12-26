package com.tomato.security;

import org.springframework.security.core.Authentication;

import java.util.UUID;

/** The caller, as read from the JWT. */
public record CurrentUser(UUID id, String role) {

    public static CurrentUser of(Authentication authentication) {
        String role = authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .filter(authority -> authority != null && authority.startsWith("ROLE_"))
                .map(authority -> authority.substring(5))
                .findFirst()
                .orElse("");
        return new CurrentUser(UUID.fromString(authentication.getName()), role);
    }

    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }
}
