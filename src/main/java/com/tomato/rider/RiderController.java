package com.tomato.rider;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderController {

    private final RiderRepository riderRepository;
    private final RiderLocationService riderLocationService;
    private final RiderRegistrationService riderRegistrationService;

    public RiderController(
            RiderRepository riderRepository,
            RiderLocationService riderLocationService,
            RiderRegistrationService riderRegistrationService) {

        this.riderRepository = riderRepository;
        this.riderLocationService = riderLocationService;
        this.riderRegistrationService = riderRegistrationService;
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> registerRider(
            @Valid @RequestBody RiderRegistrationRequest request) {

        Rider rider = riderRegistrationService.registerRider(request);

        return ResponseEntity.status(HttpStatus.CREATED).body(
                Map.of(
                        "message", "Rider registered successfully",
                        "riderId", rider.getId().toString(),
                        "userId", rider.getUser().getId().toString(),
                        "capacity", rider.getCapacity()
                )
        );
    }

    @PostMapping("/{id}/location")
    public ResponseEntity<Map<String, String>> updateLocation(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateLocationRequest request,
            Authentication authentication) {

        UUID authenticatedUserId =
                UUID.fromString(authentication.getName());

        Rider rider = riderRepository.findById(id)
                .orElseThrow(() ->
                        new IllegalArgumentException("Rider not found"));

        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority ->
                        authority.getAuthority().equals("ROLE_ADMIN"));

        if (!isAdmin &&
                !rider.getUser().getId().equals(authenticatedUserId)) {

            throw new org.springframework.security.access.AccessDeniedException(
                    "You can only update your own location");
        }

        riderLocationService.updateLocation(
                id,
                request.latitude(),
                request.longitude()
        );

        return ResponseEntity.ok(
                Map.of(
                        "message", "Rider location updated successfully",
                        "riderId", id.toString()
                )
        );
    }
}