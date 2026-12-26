package com.tomato.payment;

import com.tomato.common.Errors;
import com.tomato.order.Order;
import com.tomato.order.OrderChangedEvent;
import com.tomato.order.OrderRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher eventPublisher;

    public PaymentService(
            PaymentRepository paymentRepository,
            OrderRepository orderRepository,
            JdbcTemplate jdbc,
            ApplicationEventPublisher eventPublisher
    ) {
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
        this.jdbc = jdbc;
        this.eventPublisher = eventPublisher;
    }

    /** Returns what happened: processed, duplicate, already_paid, refund_pending or ignored. */
    @Transactional
    public String process(PaymentWebhookRequest request) {
        if (request == null || request.type() == null
                || request.id() == null || request.id().isBlank()
                || request.id().length() > 255) {
            throw Errors.badRequest("Invalid payment event");
        }
        if (!"payment.succeeded".equals(request.type())) {
            // Acknowledged, so the provider does not keep resending it.
            return "ignored";
        }
        if (request.data() == null
                || request.data().order_id() == null
                || request.data().amount() == null) {
            throw Errors.badRequest("Invalid payment event data");
        }

        // The lock makes simultaneous events for one order run one by one.
        Order order = orderRepository.findByIdForUpdate(request.data().order_id())
                .orElseThrow(() -> Errors.notFound("Order not found"));

        BigDecimal amount = request.data().amount();
        if (amount.compareTo(order.getTotal()) != 0) {
            throw Errors.badRequest("Payment amount does not match order total");
        }

        // The primary key decides which delivery of an event counts.
        int inserted = jdbc.update("""
                INSERT INTO payment_events(event_id, order_id, amount)
                VALUES (?, ?, ?) ON CONFLICT (event_id) DO NOTHING
                """, request.id(), order.getId(), amount);
        if (inserted == 0) {
            return "duplicate";
        }
        if (paymentRepository.findByOrderId(order.getId()).isPresent()) {
            return "already_paid";
        }

        Payment payment = new Payment();
        payment.setOrderId(order.getId());
        payment.setProviderEventId(request.id());
        payment.setAmount(amount);
        payment.setStatus("SUCCEEDED");
        paymentRepository.save(payment);

        // Money that arrives after a cancellation has to go back.
        boolean cancelled = "CANCELLED".equals(order.getStatus());
        order.setPaymentStatus(cancelled ? "REFUND_PENDING" : "PAID");
        orderRepository.save(order);
        eventPublisher.publishEvent(new OrderChangedEvent(order.getId()));
        return cancelled ? "refund_pending" : "processed";
    }
}
