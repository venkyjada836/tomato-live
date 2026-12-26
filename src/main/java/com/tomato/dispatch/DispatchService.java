
package com.tomato.dispatch;

import com.tomato.assignment.OrderAssignmentRepository;
import com.tomato.order.Order;
import com.tomato.order.OrderRepository;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;

import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class DispatchService {

    private static final String RIDER_LOCATIONS_KEY = "riders:locations";
    private static final double SEARCH_RADIUS_KM = 5.0;

    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final RiderOfferRepository riderOfferRepository;
    private final OrderAssignmentRepository assignmentRepository;
    private final DispatchJobRepository dispatchJobRepository;
    private final StringRedisTemplate redisTemplate;

    public DispatchService(
            OrderRepository orderRepository,
            RestaurantRepository restaurantRepository,
            RiderRepository riderRepository,
            RiderOfferRepository riderOfferRepository,
            OrderAssignmentRepository assignmentRepository,
            DispatchJobRepository dispatchJobRepository,
            StringRedisTemplate redisTemplate
    ) {
        this.orderRepository = orderRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
        this.riderOfferRepository = riderOfferRepository;
        this.assignmentRepository = assignmentRepository;
        this.dispatchJobRepository = dispatchJobRepository;
        this.redisTemplate = redisTemplate;
    }

    @Transactional
    public void dispatchOrder(UUID orderId) {

        Order order = orderRepository.findById(orderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Order not found"));

        if (!"READY".equals(order.getStatus())) {
            return;
        }

        if (assignmentRepository.existsByOrderIdAndReleasedAtIsNull(
                orderId)) {
            return;
        }

        DispatchJob job = dispatchJobRepository.findByOrderId(orderId)
                .orElseGet(() -> {
                    DispatchJob newJob = new DispatchJob();
                    newJob.setOrder(order);
                    newJob.setStatus("PENDING");
                    newJob.setAttempts(0);
                    return newJob;
                });

        if ("ASSIGNED".equals(job.getStatus())) {
            return;
        }

        if (riderOfferRepository.existsByOrderIdAndStatus(
                orderId, "PENDING")) {
            return;
        }

        job.setStatus("PENDING");
        job.setAttempts(job.getAttempts() + 1);
        dispatchJobRepository.save(job);

        Restaurant restaurant = restaurantRepository
                .findById(order.getRestaurantId())
                .orElseThrow(() ->
                        new IllegalArgumentException("Restaurant not found"));

        Point restaurantLocation = new Point(
                restaurant.getLongitude(),
                restaurant.getLatitude()
        );

        var nearbyRiders = redisTemplate.opsForGeo().radius(
                RIDER_LOCATIONS_KEY,
                new Circle(
                        restaurantLocation,
                        new Distance(SEARCH_RADIUS_KM, Metrics.KILOMETERS)
                )
        );

        if (nearbyRiders == null || nearbyRiders.getContent().isEmpty()) {
            System.out.println(
                    "No nearby riders found for order: " + orderId
            );
            return;
        }

        Set<UUID> previouslyOffered = new HashSet<>(
                riderOfferRepository.findPreviouslyOfferedRiderIds(orderId)
        );

        OffsetDateTime activeSince =
                OffsetDateTime.now(ZoneOffset.UTC).minusSeconds(60);

        Map<String, Rider> eligibleRiders = new HashMap<>();

        for (Rider rider : riderRepository
                .findByAvailableTrueAndLastSeenAtAfter(activeSince)) {

            if (previouslyOffered.contains(rider.getId())) {
                continue;
            }

            long activeAssignments =
                    assignmentRepository.countByRiderIdAndReleasedAtIsNull(
                            rider.getId()
                    );

            if (rider.getCapacity() != null
                    && activeAssignments < rider.getCapacity()) {
                eligibleRiders.put(rider.getId().toString(), rider);
            }
        }

        // Redis GEO returns riders ordered by distance.
        for (var geoResult : nearbyRiders) {

            String riderId = geoResult.getContent().getName();
            Rider rider = eligibleRiders.get(riderId);

            if (rider == null) {
                continue;
            }

            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

            RiderOffer offer = new RiderOffer();
            offer.setOrder(order);
            offer.setRider(rider);
            offer.setStatus("PENDING");
            offer.setExpiresAt(now.plusSeconds(30));

            riderOfferRepository.save(offer);

            System.out.println(
                    "Offer created for rider " + rider.getId()
                            + " and order " + orderId
            );

            return;
        }

        System.out.println(
                "No new eligible riders available for order: " + orderId
        );
    }
}
