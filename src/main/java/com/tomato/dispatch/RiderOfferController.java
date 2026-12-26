package com.tomato.dispatch;

import com.tomato.rider.RiderAccess;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders/{id}/offers")
public class RiderOfferController {

    private final RiderAccess riderAccess;
    private final DispatchRepository repository;
    private final OfferAcceptanceService acceptanceService;

    public RiderOfferController(
            RiderAccess riderAccess,
            DispatchRepository repository,
            OfferAcceptanceService acceptanceService
    ) {
        this.riderAccess = riderAccess;
        this.repository = repository;
        this.acceptanceService = acceptanceService;
    }

    @GetMapping
    public Map<String, List<RiderOfferResponse>> getOffers(
            @PathVariable("id") UUID id,
            Authentication authentication
    ) {
        riderAccess.requireSelfOrAdmin(id, authentication);
        return Map.of("offers", repository.findOpenOffers(id));
    }

    @PostMapping("/{offerId}/accept")
    public Map<String, Object> accept(
            @PathVariable("id") UUID id,
            @PathVariable("offerId") UUID offerId,
            Authentication authentication
    ) {
        riderAccess.requireSelfOrAdmin(id, authentication);
        UUID orderId = acceptanceService.accept(id, offerId);
        return Map.of(
                "message", "Order offer accepted successfully",
                "rider_id", id,
                "offer_id", offerId,
                "order_id", orderId
        );
    }

    @PostMapping("/{offerId}/decline")
    public Map<String, Object> decline(
            @PathVariable("id") UUID id,
            @PathVariable("offerId") UUID offerId,
            Authentication authentication
    ) {
        riderAccess.requireSelfOrAdmin(id, authentication);
        UUID orderId = acceptanceService.decline(id, offerId);
        return Map.of(
                "message", "Order offer declined",
                "rider_id", id,
                "offer_id", offerId,
                "order_id", orderId
        );
    }
}
