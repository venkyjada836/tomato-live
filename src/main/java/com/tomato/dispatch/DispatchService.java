package com.tomato.dispatch;

import com.tomato.dispatch.DispatchRepository.Candidate;
import com.tomato.dispatch.DispatchRepository.OrderForDispatch;
import com.tomato.rider.NearbyRider;
import com.tomato.rider.RiderLocationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Offers one READY order to the best rider. Runs only in the queue worker. */
@Service
public class DispatchService {

    private static final Logger log = LoggerFactory.getLogger(DispatchService.class);

    /** How much farther a rider already collecting on this route may be. */
    private static final double SAME_ROUTE_BONUS_KM = 0.5;

    /** A rider who let the order pass may see it again after this long, if nobody else took it. */
    private static final Duration ASK_AGAIN_AFTER = Duration.ofSeconds(60);

    private static final int RETRY_SECONDS = 2;

    private final DispatchRepository repository;
    private final RiderLocationService riderLocations;
    private final double radiusKm;
    private final double maxRadiusKm;
    private final int offerTimeoutSeconds;

    public DispatchService(
            DispatchRepository repository,
            RiderLocationService riderLocations,
            @Value("${app.dispatch.radius-km}") double radiusKm,
            @Value("${app.dispatch.max-radius-km}") double maxRadiusKm,
            @Value("${app.dispatch.offer-timeout-seconds}") int offerTimeoutSeconds
    ) {
        this.repository = repository;
        this.riderLocations = riderLocations;
        this.radiusKm = radiusKm;
        this.maxRadiusKm = Math.max(radiusKm, maxRadiusKm);
        this.offerTimeoutSeconds = offerTimeoutSeconds;
    }

    @Transactional
    public void dispatchOrder(UUID orderId) {
        // Every other worker handling this order waits on this lock.
        OrderForDispatch order = repository.lockOrder(orderId).orElse(null);
        if (order == null) {
            log.warn("Dispatch message for unknown order {}", orderId);
            return;
        }
        if (!"READY".equals(order.status())
                || repository.isAssigned(orderId)
                || repository.hasPendingOffer(orderId)) {
            return;
        }

        List<Candidate> ranked = rank(order);
        for (int i = 0; i < ranked.size(); i++) {
            UUID riderId = ranked.get(i).riderId();
            // Waiting is safe only while no other rider lock is held; after the
            // first rider, busy ones are skipped so two workers cannot deadlock.
            var load = repository.lockRider(riderId, i == 0);
            if (load.isPresent() && load.get().hasRoom()) {
                repository.createOffer(orderId, riderId, offerTimeoutSeconds);
                repository.scheduleNextAttempt(orderId, offerTimeoutSeconds + 2);
                log.info("Order {} offered to rider {}", orderId, riderId);
                return;
            }
        }
        repository.scheduleNextAttempt(orderId, RETRY_SECONDS);
        log.debug("No free rider for order {} yet", orderId);
    }

    /** Free riders, best first: not yet asked, then nearest after the same-route bonus. */
    private List<Candidate> rank(OrderForDispatch order) {
        List<NearbyRider> nearby = riderLocations.findOnlineNear(
                order.restaurantLat(), order.restaurantLng(), maxRadiusKm);
        if (nearby.isEmpty()) {
            return List.of();
        }
        Map<UUID, Double> distance = new HashMap<>();
        nearby.forEach(rider -> distance.put(rider.riderId(), rider.distanceKm()));

        List<Candidate> free = new ArrayList<>(repository.findCandidates(
                order, nearby.stream().map(NearbyRider::riderId).toList()));
        free.removeIf(candidate -> !candidate.hasRoom());

        double radius = surgeRadius(order, free, distance);
        OffsetDateTime askAgainBefore = OffsetDateTime.now().minus(ASK_AGAIN_AFTER);
        free.removeIf(candidate -> distance.get(candidate.riderId()) > radius
                || (candidate.lastOfferedAt() != null
                        && candidate.lastOfferedAt().isAfter(askAgainBefore)));

        free.sort(Comparator
                .comparing((Candidate candidate) -> candidate.lastOfferedAt() != null)
                .thenComparingDouble(candidate -> distance.get(candidate.riderId())
                        - (candidate.onSameRoute() ? SAME_ROUTE_BONUS_KM : 0)));
        return free;
    }

    /** When more orders wait here than riders are free, look farther, up to the maximum. */
    private double surgeRadius(
            OrderForDispatch order, List<Candidate> free, Map<UUID, Double> distance
    ) {
        long freeNearby = free.stream()
                .filter(candidate -> distance.get(candidate.riderId()) <= radiusKm)
                .count();
        double pressure = repository.countWaitingNear(
                order.restaurantLat(), order.restaurantLng()) / (double) Math.max(1, freeNearby);
        return Math.min(maxRadiusKm, radiusKm * Math.max(1, pressure));
    }
}
