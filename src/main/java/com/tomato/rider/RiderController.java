package com.tomato.rider;

import com.tomato.dispatch.DispatchRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
public class RiderController {

    private final RiderAccess riderAccess;
    private final RiderLocationService riderLocationService;
    private final RiderRegistrationService riderRegistrationService;
    private final DispatchRepository dispatchRepository;

    public RiderController(
            RiderAccess riderAccess,
            RiderLocationService riderLocationService,
            RiderRegistrationService riderRegistrationService,
            DispatchRepository dispatchRepository
    ) {
        this.riderAccess = riderAccess;
        this.riderLocationService = riderLocationService;
        this.riderRegistrationService = riderRegistrationService;
        this.dispatchRepository = dispatchRepository;
    }

    /** Admin only: gives an existing RIDER login its rider profile. */
    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> registerRider(
            @Valid @RequestBody RiderRegistrationRequest request
    ) {
        Rider rider = riderRegistrationService.registerRider(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "Rider registered successfully",
                "riderId", rider.getId().toString(),
                "userId", rider.getUser().getId().toString(),
                "capacity", rider.getCapacity()
        ));
    }

    @PostMapping("/{id}/location")
    public Map<String, String> updateLocation(
            @PathVariable("id") UUID id,
            @Valid @RequestBody UpdateLocationRequest request,
            Authentication authentication
    ) {
        riderAccess.requireSelfOrAdmin(id, authentication);
        riderLocationService.updateLocation(id, request.latitude(), request.longitude());
        return Map.of(
                "message", "Rider location updated successfully",
                "riderId", id.toString()
        );
    }

    @GetMapping("/{id}")
    public RiderStatusResponse getRider(
            @PathVariable("id") UUID id,
            Authentication authentication
    ) {
        riderAccess.requireSelfOrAdmin(id, authentication);
        RiderPosition position = riderLocationService.findOnline(id).orElse(null);
        var load = dispatchRepository.riderLoad(id);
        return new RiderStatusResponse(
                id,
                position != null,
                load.capacity(),
                load.active(),
                position == null ? null : position.latitude(),
                position == null ? null : position.longitude()
        );
    }
}
