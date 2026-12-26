package com.tomato.tracking;

import org.junit.jupiter.api.Test;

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
}
