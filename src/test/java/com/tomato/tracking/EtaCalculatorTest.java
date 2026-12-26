package com.tomato.tracking;

import com.tomato.rider.RiderPosition;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EtaCalculatorTest {

    private final EtaCalculator calculator = new EtaCalculator();

    @Test
    void returnsPositiveEtaForDifferentCoordinates() {
        Integer eta = calculator.estimateMinutes(
                12.9716, 77.5946, 12.9352, 77.6245);

        assertNotNull(eta);
        assertTrue(eta > 0);
    }

    @Test
    void returnsOneMinuteForNearbyCoordinates() {
        assertEquals(1, calculator.estimateMinutes(
                12.971600, 77.594600, 12.971601, 77.594601));
    }

    @Test
    void returnsNullWhenRiderPositionIsUnavailable() {
        assertNull(calculator.estimateMinutes(
                null, null, 12.9352, 77.6245));
    }

    @Test
    void returnsNullForInvalidCoordinates() {
        assertNull(calculator.estimateMinutes(
                120.0, 77.0, 12.0, 77.0));
    }

    @Test
    void etaFollowsTheOrderThroughItsSteps() {
        Instant now = Instant.parse("2026-01-01T12:00:00Z");
        UUID riderId = UUID.randomUUID();
        RiderPosition far = new RiderPosition(riderId, 12.95, 77.60, 0);
        RiderPosition near = new RiderPosition(riderId, 12.936, 77.624, 0);

        int beforePickup = calculator.estimateSeconds(order("READY", riderId), far, now);
        int afterPickup = calculator.estimateSeconds(order("PICKED_UP", riderId), far, now);
        int almostThere = calculator.estimateSeconds(order("PICKED_UP", riderId), near, now);

        assertTrue(beforePickup > afterPickup);
        assertTrue(afterPickup > almostThere);
        assertEquals(0, calculator.estimateSeconds(order("DELIVERED", null), null, now));
        assertNull(calculator.estimateSeconds(order("CANCELLED", null), null, now));
        assertNull(calculator.estimateSeconds(order("PICKED_UP", riderId), null, now));
    }

    private static TrackingSnapshot order(String status, UUID riderId) {
        return new TrackingSnapshot(UUID.randomUUID(), status, riderId,
                12.9716, 77.5946, 12.9352, 77.6245, null);
    }
}
