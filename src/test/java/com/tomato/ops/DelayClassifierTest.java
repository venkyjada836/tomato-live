package com.tomato.ops;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DelayClassifierTest {

    private static final OffsetDateTime T0 = OffsetDateTime.parse("2026-01-01T12:00:00Z");

    private static OffsetDateTime min(Integer minutes) {
        return minutes == null ? null : T0.plusMinutes(minutes);
    }

    private static DelayClassifier.Result classify(
            int now, String status, boolean offline, Integer... at) {
        return DelayClassifier.classify(new DelayClassifier.Facts(
                status, min(at[0]), min(at[1]), min(at[2]), min(at[3]),
                min(at[4]), min(at[5]), min(at[6]), offline), min(now));
    }

    @Test
    void onTimeOrderHasNoReason() {
        assertEquals(DelayReason.NONE,
                classify(10, "ACCEPTED", false, 0, 1, 2, null, null, null, null).reason());
    }

    @Test
    void namesTheStepInProgress() {
        var kitchen = classify(40, "ACCEPTED", false, 0, 1, 2, null, null, null, null);
        assertEquals(DelayReason.KITCHEN_SLOW, kitchen.reason());
        assertEquals(18, kitchen.minutesOver());
        assertEquals(DelayReason.NO_RIDER_AVAILABLE,
                classify(20, "READY", false, 0, 1, 2, 10, null, null, null).reason());
        assertEquals(DelayReason.AWAITING_PAYMENT,
                classify(9, "PLACED", false, 0, null, null, null, null, null, null).reason());
    }

    @Test
    void picksTheLargestOverrun() {
        // Accepting ran 3 min over; the trip has run 20 min over.
        assertEquals(DelayReason.SLOW_IN_TRANSIT,
                classify(72, "PICKED_UP", false, 0, 1, 9, 15, 16, 22, null).reason());
    }

    @Test
    void silentRiderComesFirst() {
        assertEquals(DelayReason.RIDER_OFFLINE,
                classify(25, "PICKED_UP", true, 0, 1, 2, 10, 11, 15, null).reason());
    }
}
