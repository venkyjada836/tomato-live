package com.tomato.tracking;

import com.tomato.assignment.OrderAssignment;
import com.tomato.assignment.OrderAssignmentRepository;
import com.tomato.order.Order;
import com.tomato.order.OrderRepository;

import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class TrackingService {

    private static final String RIDER_LOCATIONS_KEY = "riders:locations";

    private final OrderRepository orderRepository;
    private final OrderAssignmentRepository assignmentRepository;
    private final StringRedisTemplate redisTemplate;
    private final EtaCalculator etaCalculator;

    public TrackingService(
            OrderRepository orderRepository,
            OrderAssignmentRepository assignmentRepository,
            StringRedisTemplate redisTemplate,
            EtaCalculator etaCalculator
    ) {
        this.orderRepository = orderRepository;
        this.assignmentRepository = assignmentRepository;
        this.redisTemplate = redisTemplate;
        this.etaCalculator = etaCalculator;
    }

    @Transactional(readOnly = true)
    public TrackingResponse getTracking(
            UUID orderId,
            UUID requesterId,
            String actorRole
    ) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));

        boolean isOwner = order.getCustomerId().equals(requesterId);
        boolean isAdmin = "ADMIN".equals(actorRole);

        if (!isOwner && !isAdmin) {
            throw new AccessDeniedException(
                    "You are not allowed to track this order"
            );
        }

        UUID riderId = null;
        Double riderLatitude = null;
        Double riderLongitude = null;

        OrderAssignment assignment = assignmentRepository
                .findFirstByOrderIdAndReleasedAtIsNullOrderByAssignedAtDesc(
                        orderId
                )
                .orElse(null);

        if (assignment != null) {
            riderId = assignment.getRider().getId();

            List<Point> positions = redisTemplate.opsForGeo().position(
                    RIDER_LOCATIONS_KEY,
                    riderId.toString()
            );

            if (positions != null && !positions.isEmpty()
                    && positions.get(0) != null) {
                Point position = positions.get(0);
                riderLongitude = position.getX();
                riderLatitude = position.getY();
            }
        }

        return new TrackingResponse(
                order.getId(),
                order.getStatus(),
                riderId,
                riderLatitude,
                riderLongitude,
                order.getDeliveryLatitude(),
                order.getDeliveryLongitude(),
                etaCalculator.estimateMinutes(
                        riderLatitude, riderLongitude,
                        order.getDeliveryLatitude(), order.getDeliveryLongitude()
                ),
                OffsetDateTime.now(ZoneOffset.UTC)
        );
    }
}