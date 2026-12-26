
package com.tomato.dispatch;

import com.tomato.order.Order;
import com.tomato.order.OrderRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class DispatchEventListener {

    private final DispatchPublisher dispatchPublisher;
    private final DispatchJobRepository dispatchJobRepository;
    private final OrderRepository orderRepository;

    public DispatchEventListener(
            DispatchPublisher dispatchPublisher,
            DispatchJobRepository dispatchJobRepository,
            OrderRepository orderRepository
    ) {
        this.dispatchPublisher = dispatchPublisher;
        this.dispatchJobRepository = dispatchJobRepository;
        this.orderRepository = orderRepository;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleOrderReady(OrderReadyEvent event) {

        Order order = orderRepository.findById(event.orderId())
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));

        DispatchJob job = dispatchJobRepository
                .findByOrderId(event.orderId())
                .orElseGet(() -> {
                    DispatchJob newJob = new DispatchJob();
                    newJob.setOrder(order);
                    newJob.setStatus("PENDING");
                    newJob.setAttempts(0);
                    return newJob;
                });

        dispatchJobRepository.save(job);

        dispatchPublisher.publishOrderReady(event.orderId());
    }
}
