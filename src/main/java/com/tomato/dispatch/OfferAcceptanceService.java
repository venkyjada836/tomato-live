package com.tomato.dispatch;

import com.tomato.common.Errors;
import com.tomato.dispatch.DispatchRepository.LockedOffer;
import com.tomato.dispatch.DispatchRepository.OrderForDispatch;
import com.tomato.order.OrderChangedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class OfferAcceptanceService {

    private final DispatchRepository repository;
    private final ApplicationEventPublisher eventPublisher;

    public OfferAcceptanceService(
            DispatchRepository repository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.repository = repository;
        this.eventPublisher = eventPublisher;
    }

    /** Returns the order id. Locks are taken in the shared order: order, rider, offer. */
    @Transactional
    public UUID accept(UUID riderId, UUID offerId) {
        UUID orderId = findOrderId(offerId);
        OrderForDispatch order = repository.lockOrder(orderId)
                .orElseThrow(() -> Errors.notFound("Order not found"));
        var load = repository.lockRider(riderId, true)
                .orElseThrow(() -> Errors.conflict("Rider is not available"));
        LockedOffer offer = requireOpenOffer(riderId, offerId);

        if (offer.expired()) {
            // The scheduler closes it and moves the order on within a second.
            throw new ResponseStatusException(HttpStatus.GONE, "This offer has expired");
        }
        if (!"READY".equals(order.status()) || repository.isAssigned(orderId)) {
            throw Errors.conflict("This order is no longer available");
        }
        if (load.active() >= load.capacity()) {
            throw Errors.conflict("Rider has reached delivery capacity");
        }

        repository.closeOffer(offerId, "ACCEPTED");
        repository.createAssignment(orderId, riderId);
        eventPublisher.publishEvent(new OrderChangedEvent(orderId));
        return orderId;
    }

    /** The rider passes; the order goes to the next rider at once. */
    @Transactional
    public UUID decline(UUID riderId, UUID offerId) {
        UUID orderId = findOrderId(offerId);
        repository.lockOrder(orderId);
        requireOpenOffer(riderId, offerId);
        repository.closeOffer(offerId, "REJECTED");
        eventPublisher.publishEvent(new OrderReadyEvent(orderId));
        return orderId;
    }

    private UUID findOrderId(UUID offerId) {
        return repository.findOfferOrderId(offerId)
                .orElseThrow(() -> Errors.notFound("Offer not found"));
    }

    private LockedOffer requireOpenOffer(UUID riderId, UUID offerId) {
        LockedOffer offer = repository.lockOffer(offerId)
                .orElseThrow(() -> Errors.notFound("Offer not found"));
        if (!offer.riderId().equals(riderId)) {
            throw Errors.forbidden("This offer does not belong to this rider");
        }
        if ("EXPIRED".equals(offer.status())) {
            throw new ResponseStatusException(HttpStatus.GONE, "This offer has expired");
        }
        if (!"PENDING".equals(offer.status())) {
            throw Errors.conflict("This offer is no longer pending");
        }
        return offer;
    }
}
