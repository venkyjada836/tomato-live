
package com.tomato.order;

import com.tomato.assignment.OrderAssignment;
import com.tomato.assignment.OrderAssignmentRepository;
import com.tomato.dispatch.OrderReadyEvent;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.user.User;
import com.tomato.user.UserRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final RestaurantRepository restaurantRepository;
    private final OrderAssignmentRepository assignmentRepository;
    private final ApplicationEventPublisher eventPublisher;

    @PersistenceContext
    private EntityManager entityManager;

    private static final Map<String, String> ALLOWED_ROLES = Map.of(
            "ACCEPTED", "RESTAURANT",
            "READY", "RESTAURANT",
            "PICKED_UP", "RIDER",
            "DELIVERED", "RIDER"
    );

    public OrderService(
            OrderRepository orderRepository,
            UserRepository userRepository,
            RestaurantRepository restaurantRepository,
            OrderAssignmentRepository assignmentRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.restaurantRepository = restaurantRepository;
        this.assignmentRepository = assignmentRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public OrderResponse createOrder(
            UUID customerId,
            String idempotencyKey,
            CreateOrderRequest request
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException(
                    "Idempotency-Key header is required"
            );
        }

        if (idempotencyKey.length() > 255) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must not exceed 255 characters"
            );
        }

        User customer = userRepository.findById(customerId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Customer not found"
                ));

        if (!"CUSTOMER".equals(customer.getRole())) {
            throw new IllegalArgumentException(
                    "Only customers can create orders"
            );
        }

        // Lock this customer's idempotency key until the transaction ends.
        // Concurrent requests with the same key must wait for each other.
        String lockKey = customerId + ":" + idempotencyKey;

        entityManager.createNativeQuery("""
                WITH idempotency_lock AS MATERIALIZED (
                    SELECT pg_advisory_xact_lock(
                        hashtextextended(CAST(?1 AS text), 0)
                    )
                )
                SELECT 1 FROM idempotency_lock
                """)
                .setParameter(1, lockKey)
                .getSingleResult();

        // Check again after obtaining the lock.
        var existingOrder = orderRepository
                .findByCustomerIdAndIdempotencyKey(
                        customerId,
                        idempotencyKey
                );

        if (existingOrder.isPresent()) {
            return OrderResponse.from(existingOrder.get());
        }

        boolean restaurantExists = restaurantRepository
                .existsById(request.restaurantId());

        if (!restaurantExists) {
            throw new IllegalArgumentException(
                    "Restaurant not found"
            );
        }

        Order order = new Order();

        order.setCustomerId(customerId);
        order.setRestaurantId(request.restaurantId());
        order.setTotal(request.total());
        order.setDeliveryLatitude(request.deliveryLatitude());
        order.setDeliveryLongitude(request.deliveryLongitude());
        order.setIdempotencyKey(idempotencyKey);
        order.setStatus("PAYMENT_PENDING");

        Order savedOrder = orderRepository.save(order);

        return OrderResponse.from(savedOrder);
    }

    @Transactional
    public OrderResponse updateStatus(
            UUID orderId,
            String newStatus,
            String actorRole,
            UUID actorId
    ) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Order not found"
                ));

        String currentStatus = order.getStatus();

        if ("PAYMENT_PENDING".equals(currentStatus)) {
            throw new IllegalArgumentException(
                    "Order cannot be updated until payment succeeds"
            );
        }

        String requiredRole = ALLOWED_ROLES.get(newStatus);

        if (requiredRole == null) {
            throw new IllegalArgumentException(
                    "Invalid target order status"
            );
        }

        if (!requiredRole.equals(actorRole)
                && !"ADMIN".equals(actorRole)) {
            throw new AccessDeniedException(
                    "Your role is not allowed to perform this transition"
            );
        }

        boolean validTransition =
                ("PLACED".equals(currentStatus)
                        && "ACCEPTED".equals(newStatus))
                || ("ACCEPTED".equals(currentStatus)
                        && "READY".equals(newStatus))
                || ("READY".equals(currentStatus)
                        && "PICKED_UP".equals(newStatus))
                || ("PICKED_UP".equals(currentStatus)
                        && "DELIVERED".equals(newStatus));

        if (!validTransition) {
            throw new IllegalArgumentException(
                    "Invalid order transition: "
                            + currentStatus + " -> " + newStatus
            );
        }

        OrderAssignment activeAssignment = null;

        // Only the assigned rider can pick up or deliver this order.
        if ("RIDER".equals(actorRole)
                && ("PICKED_UP".equals(newStatus)
                || "DELIVERED".equals(newStatus))) {

            activeAssignment = assignmentRepository
                    .findFirstByOrderIdAndReleasedAtIsNullOrderByAssignedAtDesc(
                            orderId
                    )
                    .orElseThrow(() -> new IllegalStateException(
                            "Active rider assignment not found"
                    ));

            if (!activeAssignment.getRider().getUser().getId().equals(actorId)) {
                throw new AccessDeniedException(
                        "Only the assigned rider can update this order"
                );
            }
        }

        // Update order status.
        order.setStatus(newStatus);

        // Release rider capacity after successful delivery.
        if ("DELIVERED".equals(newStatus)) {

            if (activeAssignment == null) {
                activeAssignment = assignmentRepository
                        .findFirstByOrderIdAndReleasedAtIsNullOrderByAssignedAtDesc(
                                orderId
                        )
                        .orElseThrow(() -> new IllegalStateException(
                                "Active rider assignment not found for delivered order"
                        ));
            }

            activeAssignment.setReleasedAt(
                    OffsetDateTime.now(ZoneOffset.UTC)
            );

            assignmentRepository.save(activeAssignment);
        }

        Order savedOrder = orderRepository.save(order);

        // Publish dispatch event only when order becomes READY.
        if ("READY".equals(newStatus)) {
            eventPublisher.publishEvent(
                    new OrderReadyEvent(savedOrder.getId())
            );
        }

        return OrderResponse.from(savedOrder);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(
            UUID orderId,
            UUID requesterId,
            String actorRole
    ) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Order not found"
                ));

        boolean isOwner = order.getCustomerId().equals(requesterId);
        boolean isAdmin = "ADMIN".equals(actorRole);

        if (!isOwner && !isAdmin) {
            throw new AccessDeniedException(
                    "You are not allowed to view this order"
            );
        }

        return OrderResponse.from(order);
    }
}
