
package com.tomato.dispatch;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Component
public class OfferExpiryScheduler {

    private final RiderOfferRepository riderOfferRepository;
    private final DispatchService dispatchService;

    public OfferExpiryScheduler(
            RiderOfferRepository riderOfferRepository,
            DispatchService dispatchService
    ) {
        this.riderOfferRepository = riderOfferRepository;
        this.dispatchService = dispatchService;
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void processExpiredOffers() {

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        List<RiderOffer> expiredOffers =
                riderOfferRepository.findByStatusAndExpiresAtBefore(
                        "PENDING",
                        now
                );

        for (RiderOffer offer : expiredOffers) {

            if (!"PENDING".equals(offer.getStatus())) {
                continue;
            }

            UUID orderId = offer.getOrder().getId();

            offer.setStatus("EXPIRED");
            offer.setRespondedAt(now);

            riderOfferRepository.save(offer);

            System.out.println(
                    "Offer expired: " + offer.getId()
                            + " for order: " + orderId
            );

            // Try the next eligible rider.
            dispatchService.dispatchOrder(orderId);
        }
    }
}
