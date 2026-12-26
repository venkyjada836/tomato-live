package com.tomato.order;

import java.util.Map;
import java.util.Set;

/** The only place that says which status changes are legal, and who may make them. */
public final class OrderStateMachine {

    public static final String PLACED = "PLACED";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String READY = "READY";
    public static final String PICKED_UP = "PICKED_UP";
    public static final String DELIVERED = "DELIVERED";
    public static final String CANCELLED = "CANCELLED";

    private static final Map<String, Set<String>> NEXT = Map.of(
            PLACED, Set.of(ACCEPTED, CANCELLED),
            ACCEPTED, Set.of(READY, CANCELLED),
            READY, Set.of(PICKED_UP, CANCELLED),
            PICKED_UP, Set.of(DELIVERED),
            DELIVERED, Set.of(),
            CANCELLED, Set.of()
    );

    private static final Map<String, Set<String>> ROLES = Map.of(
            ACCEPTED, Set.of("RESTAURANT", "ADMIN"),
            READY, Set.of("RESTAURANT", "ADMIN"),
            PICKED_UP, Set.of("RIDER", "ADMIN"),
            DELIVERED, Set.of("RIDER", "ADMIN"),
            CANCELLED, Set.of("CUSTOMER", "RESTAURANT", "ADMIN")
    );

    private OrderStateMachine() {
    }

    public static boolean isTarget(String status) {
        return ROLES.containsKey(status);
    }

    public static boolean isLegal(String from, String to) {
        return NEXT.getOrDefault(from, Set.of()).contains(to);
    }

    public static boolean roleMaySet(String role, String to) {
        return ROLES.getOrDefault(to, Set.of()).contains(role);
    }

    /** Customers and restaurants may cancel until the food is READY; after that only an admin. */
    public static boolean roleMayCancelFrom(String role, String from) {
        return "ADMIN".equals(role) || PLACED.equals(from) || ACCEPTED.equals(from);
    }

    public static boolean isTerminal(String status) {
        return DELIVERED.equals(status) || CANCELLED.equals(status);
    }
}
