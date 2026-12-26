package com.tomato.support;

import com.tomato.order.Order;
import com.tomato.order.OrderRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class SupportService {

    private final OrderRepository orderRepository;

    public SupportService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Transactional(readOnly = true)
    public SupportResponse answer(UUID customerId, SupportRequest request) {

        Order order = orderRepository.findById(request.orderId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Order not found"
                ));

        if (!order.getCustomerId().equals(customerId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You are not allowed to access this order"
            );
        }

        String status = order.getStatus();

        String answer = switch (status) {
            case "PAYMENT_PENDING" ->
                    "Your payment is still pending. Your order has not entered processing.";
            case "PLACED" ->
                    "Your order has been placed and is waiting for restaurant acceptance.";
            case "ACCEPTED" ->
                    "The restaurant has accepted your order. It is being prepared.";
            case "READY" ->
                    "Your order is ready and waiting for rider pickup.";
            case "PICKED_UP" ->
                    "The rider has picked up your order. It is on the way.";
            case "DELIVERED" ->
                    "Your order has been delivered.";
            case "CANCELLED" ->
                    "Your order has been cancelled.";
            default ->
                    "Your current order status is " + status
                            + ". More information is not available.";
        };

        return new SupportResponse(
                order.getId(),
                status,
                answer
        );
    }
}