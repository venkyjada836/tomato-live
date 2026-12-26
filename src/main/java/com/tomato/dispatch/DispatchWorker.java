package com.tomato.dispatch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class DispatchWorker {

    private static final Logger log = LoggerFactory.getLogger(DispatchWorker.class);

    private final DispatchService dispatchService;

    public DispatchWorker(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    /**
     * Failures are logged and the message is dropped. Requeueing would loop on a
     * bad message, and the job row already guarantees another attempt.
     */
    @RabbitListener(queues = DispatchRabbitConfig.DISPATCH_QUEUE, concurrency = "4-12")
    public void handleDispatchMessage(String orderId) {
        try {
            dispatchService.dispatchOrder(UUID.fromString(orderId));
        } catch (RuntimeException exception) {
            log.error("Dispatch failed for order {}", orderId, exception);
        }
    }
}
