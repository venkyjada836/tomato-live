package com.tomato.dispatch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

@Component
public class DispatchPublisher {

    private static final Logger log = LoggerFactory.getLogger(DispatchPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public DispatchPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderReady(OrderReadyEvent event) {
        publish(event.orderId());
    }

    /** A failed publish is not an error for the caller: DispatchScheduler picks the job up. */
    public void publish(UUID orderId) {
        try {
            rabbitTemplate.convertAndSend(
                    DispatchRabbitConfig.DISPATCH_EXCHANGE,
                    DispatchRabbitConfig.DISPATCH_ROUTING_KEY,
                    orderId.toString()
            );
        } catch (AmqpException exception) {
            log.warn("Could not queue order {}, it will be retried: {}",
                    orderId, exception.getMessage());
        }
    }
}
