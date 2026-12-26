
package com.tomato.dispatch;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class DispatchWorker {

    private final DispatchService dispatchService;

    public DispatchWorker(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @RabbitListener(
            queues = DispatchRabbitConfig.DISPATCH_QUEUE
    )
    public void handleDispatchMessage(String orderId) {

        UUID id;

        try {
            id = UUID.fromString(orderId);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "Invalid order ID in dispatch message",
                    exception
            );
        }

        dispatchService.dispatchOrder(id);
    }
}
