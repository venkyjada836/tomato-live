package com.tomato.tracking;

import com.tomato.order.OrderChangedEvent;
import com.tomato.rider.RiderPosition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * Announces changes on a Redis channel, so a customer connected to one app
 * instance sees pings and status changes handled by another.
 */
@Component
public class TrackingChannel {

    public static final String NAME = "tracking:updates";

    private static final Logger log = LoggerFactory.getLogger(TrackingChannel.class);

    private final StringRedisTemplate redisTemplate;

    public TrackingChannel(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void riderMoved(RiderPosition position) {
        redisTemplate.convertAndSend(NAME, "rider|" + position.riderId()
                + "|" + position.latitude()
                + "|" + position.longitude()
                + "|" + position.seenAtMillis());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderChanged(OrderChangedEvent event) {
        try {
            redisTemplate.convertAndSend(NAME, "order|" + event.orderId());
        } catch (RuntimeException exception) {
            // The change is already committed; trackers catch up on their next refresh.
            log.warn("Could not announce order {}: {}", event.orderId(), exception.getMessage());
        }
    }

    /** Parsed form of a channel message; position is null for an order change. */
    public record Update(UUID orderId, RiderPosition position) {

        static Update parse(String message) {
            String[] parts = message.split("\\|");
            if (parts[0].equals("order")) {
                return new Update(UUID.fromString(parts[1]), null);
            }
            return new Update(null, new RiderPosition(
                    UUID.fromString(parts[1]),
                    Double.parseDouble(parts[2]),
                    Double.parseDouble(parts[3]),
                    Long.parseLong(parts[4])));
        }
    }
}
