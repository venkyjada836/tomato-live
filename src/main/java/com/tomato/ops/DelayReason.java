package com.tomato.ops;

public enum DelayReason {
    NONE("Every step is within its usual time."),
    AWAITING_PAYMENT("The payment has not been confirmed yet."),
    RESTAURANT_SLOW_TO_ACCEPT("The restaurant took longer than usual to accept the order."),
    KITCHEN_SLOW("The kitchen is taking longer than usual to prepare the food."),
    NO_RIDER_AVAILABLE("The food is ready, but no nearby rider has taken the order in the usual time."),
    RIDER_SLOW_TO_PICK_UP("A rider was assigned, but collecting the food is taking longer than usual."),
    SLOW_IN_TRANSIT("The rider has the food, but the trip is taking longer than usual."),
    RIDER_OFFLINE("The assigned rider's app has stopped sending its location."),
    CANCELLED("The order was cancelled.");

    private final String explanation;

    DelayReason(String explanation) {
        this.explanation = explanation;
    }

    public String explanation() {
        return explanation;
    }
}
