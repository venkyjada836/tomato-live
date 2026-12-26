
package com.tomato.dispatch;

import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class OfferAcceptanceController {

    private final RiderRepository riderRepository;
    private final OfferAcceptanceService acceptanceService;

    public OfferAcceptanceController(
            RiderRepository riderRepository,
            OfferAcceptanceService acceptanceService
    ) {
        this.riderRepository = riderRepository;
        this.acceptanceService = acceptanceService;
    }

    @PostMapping("/{id}/offers/{offerId}/accept")
    public ResponseEntity<?> acceptOffer(
            @PathVariable UUID id,
            @PathVariable UUID offerId,
            Authentication authentication
    ) {
        UUID authenticatedUserId =
                UUID.fromString(authentication.getName());

        Rider rider = riderRepository.findById(id)
                .orElseThrow(() ->
                        new IllegalArgumentException("Rider not found"));

        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority ->
                        authority.getAuthority().equals("ROLE_ADMIN"));

        if (!isAdmin
                && !rider.getUser().getId().equals(authenticatedUserId)) {
            return ResponseEntity.status(403)
                    .body(Map.of("message", "Access denied"));
        }

        boolean accepted =
                acceptanceService.acceptOffer(id, offerId);

        if (!accepted) {
            return ResponseEntity.status(410).body(Map.of(
                    "message", "This offer has expired"
            ));
        }

        return ResponseEntity.ok(Map.of(
                "message", "Order offer accepted successfully",
                "rider_id", id,
                "offer_id", offerId
        ));
    }
}
