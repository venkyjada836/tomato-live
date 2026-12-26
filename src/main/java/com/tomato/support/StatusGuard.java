package com.tomato.support;

import java.util.regex.Pattern;

/** Rejects a model answer that states a status the order does not have. */
public final class StatusGuard {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE;
    private static final String DONE = "\\b(has been|have been|was|were|is|been|has|got)\\s+"
            + "(already\\s+|just\\s+|now\\s+|successfully\\s+)*";

    private static final Pattern DELIVERED = Pattern.compile(
            DONE + "(delivered|arrived)\\b|\\bdelivered (at|on)\\b", FLAGS);
    private static final Pattern PICKED_UP = Pattern.compile(
            DONE + "(picked up|collected)\\b|\\bout for delivery\\b|\\bon (its|the|their|his|her) way\\b"
                    + "|\\ben route\\b", FLAGS);
    private static final Pattern CANCELLED = Pattern.compile(DONE + "cancell?ed\\b", FLAGS);
    private static final Pattern READY = Pattern.compile(
            "\\b(food|order|meal) is (now |already )?ready\\b", FLAGS);

    private StatusGuard() {
    }

    public static boolean contradicts(String answer, String status) {
        boolean delivered = "DELIVERED".equals(status);
        boolean pickedUp = delivered || "PICKED_UP".equals(status);
        return (!delivered && DELIVERED.matcher(answer).find())
                || (!pickedUp && PICKED_UP.matcher(answer).find())
                || (!"CANCELLED".equals(status) && CANCELLED.matcher(answer).find())
                || (!pickedUp && !"READY".equals(status) && READY.matcher(answer).find());
    }
}
