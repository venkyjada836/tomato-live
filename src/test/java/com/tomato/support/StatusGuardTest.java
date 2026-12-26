package com.tomato.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StatusGuardTest {

    @Test
    void rejectsAStatusTheOrderDoesNotHave() {
        assertTrue(StatusGuard.contradicts("Your order has been delivered.", "PICKED_UP"));
        assertTrue(StatusGuard.contradicts("It was already picked up.", "READY"));
        assertTrue(StatusGuard.contradicts("Your rider is on the way!", "ACCEPTED"));
        assertTrue(StatusGuard.contradicts("The order was canceled.", "PLACED"));
        assertTrue(StatusGuard.contradicts("Your food is ready.", "ACCEPTED"));
    }

    @Test
    void acceptsTheRealStatus() {
        assertFalse(StatusGuard.contradicts("Your order has been delivered.", "DELIVERED"));
        assertFalse(StatusGuard.contradicts("It is on the way.", "PICKED_UP"));
        assertFalse(StatusGuard.contradicts(
                "The kitchen is cooking; it should be delivered in 25 minutes.", "ACCEPTED"));
    }
}
