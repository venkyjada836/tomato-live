package com.tomato.order;

import java.util.UUID;

/** The order's status or rider changed; live trackers should refresh. */
public record OrderChangedEvent(UUID orderId) {
}
