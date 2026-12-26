package com.tomato.order;

import com.tomato.assignment.OrderAssignment;
import com.tomato.assignment.OrderAssignmentRepository;
import com.tomato.common.Errors;
import com.tomato.dispatch.DispatchRepository;
import com.tomato.dispatch.OrderReadyEvent;
import com.tomato.restaurant.RestaurantRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.UUID;

import static com.tomato.order.OrderStateMachine.ACCEPTED;
import static com.tomato.order.OrderStateMachine.CANCELLED;
import static com.tomato.order.OrderStateMachine.DELIVERED;
import static com.tomato.order.OrderStateMachine.PICKED_UP;
import static com.tomato.order.OrderStateMachine.PLACED;
import static com.tomato.order.OrderStateMachine.READY;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final OrderAssignmentRepository assignmentRepository;
    private final DispatchRepository dispatchRepository;
    private final OrderAccess orderAccess;
    private final OrderTimeline timeline;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher eventPublisher;

    public OrderService(
            OrderRepository orderRepository,
            RestaurantRepository restaurantRepository,
            OrderAssignmentRepository assignmentRepository,
            DispatchRepository dispatchRepository,
            OrderAccess orderAccess,
            OrderTimeline timeline,
            JdbcTemplate jdbc,
            ApplicationEventPublisher eventPublisher
    ) {
        this.orderRepository = orderRepository;
        this.restaurantRepository = restaurantRepository;
        this.assignmentRepository = assignmentRepository;
        this.dispatchRepository = dispatchRepository;
        this.orderAccess = orderAccess;
        this.timeline = timeline;
        this.jdbc = jdbc;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public OrderResponse createOrder(
            UUID customerId,
            String idempotencyKey,
            CreateOrderRequest request
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw Errors.badRequest("Idempotency-Key header is required");
        }
        if (idempotencyKey.length() > 255) {
            throw Errors.badRequest("Idempotency-Key must not exceed 255 characters");
        }

        // Concurrent requests with the same key wait here for the first to commit.
        jdbc.query(
                "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                (rs, row) -> row,
                customerId + ":" + idempotencyKey
        );

        String requestHash = hash(request);
        var existing = orderRepository.findByCustomerIdAndIdempotencyKey(
                customerId, idempotencyKey);
        if (existing.isPresent()) {
            String firstHash = existing.get().getRequestHash();
            if (firstHash != null && !firstHash.equals(requestHash)) {
                throw Errors.conflict(
                        "Idempotency-Key was already used for a different order");
            }
            return OrderResponse.from(existing.get());
        }

        if (!restaurantRepository.existsById(request.restaurantId())) {
            throw Errors.notFound("Restaurant not found");
        }

        Order order = new Order();
        order.setCustomerId(customerId);
        order.setRestaurantId(request.restaurantId());
        order.setTotal(request.total());
        order.setDeliveryLatitude(request.deliveryLatitude());
        order.setDeliveryLongitude(request.deliveryLongitude());
        order.setIdempotencyKey(idempotencyKey);
        order.setRequestHash(requestHash);
        order.setStatus(PLACED);

        // Flushed so the timeline row below can reference it.
        Order saved = orderRepository.saveAndFlush(order);
        timeline.record(saved.getId(), PLACED, "CUSTOMER");
        return OrderResponse.from(saved);
    }

    @Transactional
    public OrderResponse updateStatus(
            UUID orderId,
            String requestedStatus,
            String actorRole,
            UUID actorId
    ) {
        String newStatus = "CANCELED".equals(requestedStatus) ? CANCELLED : requestedStatus;
        if (!OrderStateMachine.isTarget(newStatus)) {
            throw Errors.badRequest("Unknown target order status");
        }

        // The row lock makes simultaneous updates of one order run one by one.
        // It is also the first lock taken by dispatch and by offer acceptance.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> Errors.notFound("Order not found"));

        if (!OrderStateMachine.roleMaySet(actorRole, newStatus)) {
            throw Errors.forbidden("Your role is not allowed to perform this transition");
        }
        if ("CUSTOMER".equals(actorRole) && !order.getCustomerId().equals(actorId)) {
            throw Errors.forbidden("This is not your order");
        }
        if ("RESTAURANT".equals(actorRole) && !orderAccess.ownsRestaurant(order, actorId)) {
            throw Errors.forbidden("This order belongs to another restaurant");
        }

        String currentStatus = order.getStatus();
        if (!OrderStateMachine.isLegal(currentStatus, newStatus)) {
            throw Errors.conflict(
                    "Invalid order transition: " + currentStatus + " -> " + newStatus);
        }

        switch (newStatus) {
            case ACCEPTED -> {
                if (!"PAID".equals(order.getPaymentStatus())) {
                    throw Errors.conflict("Order cannot be accepted until payment succeeds");
                }
            }
            case PICKED_UP -> requireAssignment(orderId, actorRole, actorId);
            case DELIVERED -> release(requireAssignment(orderId, actorRole, actorId));
            case CANCELLED -> cancel(order, actorRole);
            default -> {
            }
        }

        order.setStatus(newStatus);
        Order saved = orderRepository.saveAndFlush(order);
        timeline.record(orderId, newStatus, actorRole);

        if (READY.equals(newStatus)) {
            // Saved in this transaction: if RabbitMQ is down, the job is retried later.
            dispatchRepository.createJob(orderId);
            eventPublisher.publishEvent(new OrderReadyEvent(orderId));
        }
        eventPublisher.publishEvent(new OrderChangedEvent(orderId));
        return OrderResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID orderId, UUID requesterId, String actorRole) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> Errors.notFound("Order not found"));
        orderAccess.requireView(order, requesterId, actorRole);
        return OrderResponse.from(order);
    }

    private OrderAssignment requireAssignment(UUID orderId, String actorRole, UUID actorId) {
        OrderAssignment assignment = assignmentRepository
                .findFirstByOrderIdAndReleasedAtIsNullOrderByAssignedAtDesc(orderId)
                .orElseThrow(() -> Errors.conflict("No rider is assigned to this order"));
        if ("RIDER".equals(actorRole)
                && !assignment.getRider().getUser().getId().equals(actorId)) {
            throw Errors.forbidden("Only the assigned rider can update this order");
        }
        return assignment;
    }

    private void release(OrderAssignment assignment) {
        assignment.setReleasedAt(OffsetDateTime.now(ZoneOffset.UTC));
        assignmentRepository.save(assignment);
    }

    private void cancel(Order order, String actorRole) {
        if (!OrderStateMachine.roleMayCancelFrom(actorRole, order.getStatus())) {
            throw Errors.conflict("The food is ready; only support can cancel this order now");
        }
        assignmentRepository
                .findFirstByOrderIdAndReleasedAtIsNullOrderByAssignedAtDesc(order.getId())
                .ifPresent(this::release);
        dispatchRepository.cancelOrder(order.getId());
        if ("PAID".equals(order.getPaymentStatus())) {
            order.setPaymentStatus("REFUND_PENDING");
        }
    }

    private static String hash(CreateOrderRequest request) {
        String canonical = request.restaurantId()
                + "|" + request.total().stripTrailingZeros().toPlainString()
                + "|" + request.deliveryLatitude()
                + "|" + request.deliveryLongitude();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
