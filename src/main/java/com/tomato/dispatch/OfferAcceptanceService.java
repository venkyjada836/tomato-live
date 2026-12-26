
package com.tomato.dispatch;

import com.tomato.assignment.OrderAssignment;
import com.tomato.assignment.OrderAssignmentRepository;
import com.tomato.order.Order;
import com.tomato.order.OrderRepository;
import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Service
public class OfferAcceptanceService {

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final RiderOfferRepository riderOfferRepository;
    private final OrderAssignmentRepository assignmentRepository;
    private final DispatchJobRepository dispatchJobRepository;

    public OfferAcceptanceService(
            OrderRepository orderRepository,
            RiderRepository riderRepository,
            RiderOfferRepository riderOfferRepository,
            OrderAssignmentRepository assignmentRepository,
            DispatchJobRepository dispatchJobRepository
    ) {
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.riderOfferRepository = riderOfferRepository;
        this.assignmentRepository = assignmentRepository;
        this.dispatchJobRepository = dispatchJobRepository;
    }

    @Transactional
    public boolean acceptOffer(UUID riderId, UUID offerId) {

        RiderOffer offer = riderOfferRepository.findByIdForUpdate(offerId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Offer not found"));

        if (!offer.getRider().getId().equals(riderId)) {
            throw new IllegalArgumentException(
                    "This offer does not belong to this rider");
        }

        Order order = orderRepository.findByIdForUpdate(
                offer.getOrder().getId()
        ).orElseThrow(() ->
                new IllegalArgumentException("Order not found"));

        Rider rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Rider not found"));

        if (!"PENDING".equals(offer.getStatus())) {
            throw new IllegalArgumentException(
                    "This offer is no longer pending");
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        if (offer.getExpiresAt() == null
                || !offer.getExpiresAt().isAfter(now)) {

            offer.setStatus("EXPIRED");
            offer.setRespondedAt(now);
            riderOfferRepository.save(offer);
            return false;
        }

        if (!"READY".equals(order.getStatus())) {
            throw new IllegalArgumentException(
                    "This order is no longer available for dispatch");
        }

        if (!rider.getAvailable()) {
            throw new IllegalArgumentException("Rider is not available");
        }

        long activeAssignments =
                assignmentRepository.countByRiderIdAndReleasedAtIsNull(
                        riderId);

        if (rider.getCapacity() == null
                || activeAssignments >= rider.getCapacity()) {
            throw new IllegalArgumentException(
                    "Rider has reached delivery capacity");
        }

        if (assignmentRepository.existsByOrderIdAndReleasedAtIsNull(
                order.getId())) {
            throw new IllegalArgumentException(
                    "Order has already been assigned");
        }

        offer.setStatus("ACCEPTED");
        offer.setRespondedAt(now);
        riderOfferRepository.save(offer);

        OrderAssignment assignment = new OrderAssignment();
        assignment.setOrder(order);
        assignment.setRider(rider);
        assignmentRepository.save(assignment);

        riderOfferRepository.findByOrderIdAndStatus(
                order.getId(), "PENDING"
        ).ifPresent(otherOffer -> {
            otherOffer.setStatus("REJECTED");
            otherOffer.setRespondedAt(now);
            riderOfferRepository.save(otherOffer);
        });

        dispatchJobRepository.findByOrderId(order.getId())
                .ifPresent(job -> {
                    job.setStatus("ASSIGNED");
                    dispatchJobRepository.save(job);
                });

        return true;
    }
}
