
package com.tomato.dispatch;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class DispatchPublisher {

    private final RabbitTemplate rabbitTemplate;

    public DispatchPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void publishOrderReady(UUID orderId) {
        rabbitTemplate.convertAndSend(
                DispatchRabbitConfig.DISPATCH_EXCHANGE,
                DispatchRabbitConfig.DISPATCH_ROUTING_KEY,
                orderId.toString()
        );
    }
}
