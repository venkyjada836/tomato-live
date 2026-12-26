
package com.tomato.payment;

import com.tomato.order.Order;
import com.tomato.order.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;

    public PaymentService(
            PaymentRepository paymentRepository,
            OrderRepository orderRepository
    ) {
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
    }

    @Transactional
    public void processSuccessfulPayment(PaymentWebhookRequest request) {

        if (request == null
                || request.id() == null
                || request.id().isBlank()
                || request.type() == null
                || request.data() == null
                || request.data().order_id() == null
                || request.data().amount() == null) {
            throw new IllegalArgumentException(
                    "Invalid payment event data"
            );
        }

        if (!"payment.succeeded".equals(request.type())) {
            throw new IllegalArgumentException(
                    "Unsupported payment event type"
            );
        }

        if (request.data().amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "Payment amount must be greater than zero"
            );
        }

        // Lock the order so simultaneous webhook requests
        // for the same order are processed one at a time.
        Order order = orderRepository.findByIdForUpdate(
                request.data().order_id()
        ).orElseThrow(() ->
                new IllegalArgumentException("Order not found")
        );

        // Check for an already-processed provider event
        // after acquiring the order lock.
        var existingEvent = paymentRepository.findByProviderEventId(
                request.id()
        );

        if (existingEvent.isPresent()) {

            Payment existingPayment = existingEvent.get();

            if (!existingPayment.getOrderId().equals(order.getId())
                    || existingPayment.getAmount()
                    .compareTo(request.data().amount()) != 0) {
                throw new IllegalArgumentException(
                        "Payment event data does not match the existing payment"
                );
            }

            // Exact duplicate webhook: safely acknowledge it.
            return;
        }

        // Prevent a second, different payment event from
        // creating another payment for the same order.
        var existingPayment = paymentRepository.findByOrderId(
                order.getId()
        );

        if (existingPayment.isPresent()) {
            throw new IllegalArgumentException(
                    "Payment already exists for this order"
            );
        }

        if (!"PAYMENT_PENDING".equals(order.getStatus())) {
            throw new IllegalArgumentException(
                    "Order is not waiting for payment"
            );
        }

        BigDecimal receivedAmount = request.data().amount();

        if (receivedAmount.compareTo(order.getTotal()) != 0) {
            throw new IllegalArgumentException(
                    "Payment amount does not match order total"
            );
        }

        Payment payment = new Payment();
        payment.setOrderId(order.getId());
        payment.setProviderEventId(request.id());
        payment.setAmount(receivedAmount);
        payment.setStatus("SUCCEEDED");

        paymentRepository.save(payment);

        order.setStatus("PLACED");
        orderRepository.save(order);
    }
}
