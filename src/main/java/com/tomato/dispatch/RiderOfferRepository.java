
package com.tomato.dispatch;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderOfferRepository
        extends JpaRepository<RiderOffer, UUID> {

    List<RiderOffer> findByRiderIdAndStatus(
            UUID riderId,
            String status
    );

    Optional<RiderOffer> findByIdAndRiderId(
            UUID offerId,
            UUID riderId
    );

    Optional<RiderOffer> findByOrderIdAndStatus(
            UUID orderId,
            String status
    );

    boolean existsByOrderIdAndStatus(
            UUID orderId,
            String status
    );

    // All riders who have previously received an offer for this order.
    @Query("SELECT o.rider.id FROM RiderOffer o WHERE o.order.id = :orderId")
    List<UUID> findPreviouslyOfferedRiderIds(
            @Param("orderId") UUID orderId
    );

    // Offers whose 30-second acceptance window has expired.
    List<RiderOffer> findByStatusAndExpiresAtBefore(
            String status,
            OffsetDateTime expiresAt
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM RiderOffer o WHERE o.id = :offerId")
    Optional<RiderOffer> findByIdForUpdate(
            @Param("offerId") UUID offerId
    );
}
