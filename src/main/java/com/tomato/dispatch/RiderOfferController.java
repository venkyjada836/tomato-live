package com.tomato.dispatch;

import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderOfferController {

    private final RiderRepository riderRepository;
    private final RiderOfferRepository riderOfferRepository;

    public RiderOfferController(
            RiderRepository riderRepository,
            RiderOfferRepository riderOfferRepository
    ) {
        this.riderRepository = riderRepository;
        this.riderOfferRepository = riderOfferRepository;
    }

    @GetMapping("/{id}/offers")
    public ResponseEntity<?> getOffers(
            @PathVariable UUID id,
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

        List<RiderOfferResponse> offers =
                riderOfferRepository
                        .findByRiderIdAndStatus(id, "PENDING")
                        .stream()
                        .map(RiderOfferResponse::from)
                        .toList();

        return ResponseEntity.ok(Map.of("offers", offers));
    }
}