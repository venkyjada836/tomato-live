package com.tomato.order;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class OrderStateMachineTest {

    private static final List<String> ALL = List.of(
            "PLACED", "ACCEPTED", "READY", "PICKED_UP", "DELIVERED", "CANCELLED");

    @Test
    void allowsOnlyTheListedTransitions() {
        Set<String> legal = Set.of(
                "PLACED>ACCEPTED", "ACCEPTED>READY", "READY>PICKED_UP", "PICKED_UP>DELIVERED",
                "PLACED>CANCELLED", "ACCEPTED>CANCELLED", "READY>CANCELLED");
        for (String from : ALL) {
            for (String to : ALL) {
                assertEquals(legal.contains(from + ">" + to),
                        OrderStateMachine.isLegal(from, to), from + " -> " + to);
            }
        }
    }

    @Test
    void onlyAnAdminCancelsOnceFoodIsReady() {
        assertTrue(OrderStateMachine.roleMayCancelFrom("CUSTOMER", "ACCEPTED"));
        assertFalse(OrderStateMachine.roleMayCancelFrom("CUSTOMER", "READY"));
        assertFalse(OrderStateMachine.roleMayCancelFrom("RESTAURANT", "READY"));
        assertTrue(OrderStateMachine.roleMayCancelFrom("ADMIN", "READY"));
        assertFalse(OrderStateMachine.roleMaySet("RIDER", "CANCELLED"));
    }
}
