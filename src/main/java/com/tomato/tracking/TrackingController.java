package com.tomato.tracking;

import com.tomato.security.CurrentUser;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {

    private final TrackingService trackingService;
    private final TrackingHub trackingHub;

    public TrackingController(TrackingService trackingService, TrackingHub trackingHub) {
        this.trackingService = trackingService;
        this.trackingHub = trackingHub;
    }

    /**
     * Server-Sent Events named "tracking": one at once, then one on every rider
     * ping and status change. The stream ends when the order does.
     */
    @GetMapping(value = "/{orderId}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter trackOrder(
            @PathVariable("orderId") UUID orderId,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.of(authentication);
        // Checked before the stream starts, so errors are still ordinary JSON.
        trackingService.requireAccess(orderId, user.id(), user.role());
        return trackingHub.subscribe(orderId);
    }
}
