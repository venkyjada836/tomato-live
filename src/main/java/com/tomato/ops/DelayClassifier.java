package com.tomato.ops;

import java.time.Duration;
import java.time.OffsetDateTime;

/** Finds which step made an order late, using only recorded times. */
public final class DelayClassifier {

    static final Duration PAY = Duration.ofMinutes(5);
    static final Duration ACCEPT = Duration.ofMinutes(5);
    static final Duration COOK = Duration.ofMinutes(20);
    static final Duration ASSIGN = Duration.ofMinutes(2);
    static final Duration PICK_UP = Duration.ofMinutes(12);
    static final Duration TRANSIT = Duration.ofMinutes(30);

    /** Times are null for steps not reached yet. */
    public record Facts(
            String status,
            OffsetDateTime placedAt,
            OffsetDateTime paidAt,
            OffsetDateTime acceptedAt,
            OffsetDateTime readyAt,
            OffsetDateTime assignedAt,
            OffsetDateTime pickedUpAt,
            OffsetDateTime deliveredAt,
            boolean riderOffline
    ) {
    }

    public record Result(DelayReason reason, long minutesOver) {
    }

    private DelayClassifier() {
    }

    /** The step that ran over by the most. A step still in progress is measured up to now. */
    public static Result classify(Facts facts, OffsetDateTime now) {
        if ("CANCELLED".equals(facts.status())) {
            return new Result(DelayReason.CANCELLED, 0);
        }

        DelayReason worst = DelayReason.NONE;
        Duration worstOver = Duration.ZERO;
        Object[][] steps = {
                {DelayReason.AWAITING_PAYMENT, facts.placedAt(), facts.paidAt(), PAY},
                {DelayReason.RESTAURANT_SLOW_TO_ACCEPT, facts.paidAt(), facts.acceptedAt(), ACCEPT},
                {DelayReason.KITCHEN_SLOW, facts.acceptedAt(), facts.readyAt(), COOK},
                {DelayReason.NO_RIDER_AVAILABLE, facts.readyAt(), facts.assignedAt(), ASSIGN},
                {DelayReason.RIDER_SLOW_TO_PICK_UP, facts.assignedAt(), facts.pickedUpAt(), PICK_UP},
                {DelayReason.SLOW_IN_TRANSIT, facts.pickedUpAt(), facts.deliveredAt(), TRANSIT},
        };
        for (Object[] step : steps) {
            OffsetDateTime start = (OffsetDateTime) step[1];
            if (start == null) {
                continue;
            }
            OffsetDateTime end = step[2] == null ? now : (OffsetDateTime) step[2];
            Duration over = Duration.between(start, end).minus((Duration) step[3]);
            if (over.compareTo(worstOver) > 0) {
                worst = (DelayReason) step[0];
                worstOver = over;
            }
        }

        // A silent rider is the thing to act on now, whatever happened earlier.
        if (facts.riderOffline()) {
            worst = DelayReason.RIDER_OFFLINE;
        }
        return new Result(worst, worstOver.toMinutes());
    }
}
