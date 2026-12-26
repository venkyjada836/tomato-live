
package com.tomato.dispatch;

import java.util.UUID;

public record OrderReadyEvent(UUID orderId) {
}
