
package com.tomato.tracking;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {

    private static final Logger log =
            LoggerFactory.getLogger(TrackingController.class);

    private final TrackingService trackingService;

    private final ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(4);

    public TrackingController(TrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @GetMapping(
            value = "/{orderId}/track",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE
    )
    public SseEmitter trackOrder(
            @PathVariable UUID orderId,
            Authentication authentication
    ) {
        UUID requesterId = UUID.fromString(authentication.getName());

        String actorRole = authentication.getAuthorities()
                .stream()
                .map(authority -> authority.getAuthority())
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring(5))
                .findFirst()
                .orElse("");

        // IMPORTANT:
        // Check order existence and ownership synchronously.
        // Any AccessDeniedException is handled before SSE starts.
        trackingService.getTracking(orderId, requesterId, actorRole);

        SseEmitter emitter = new SseEmitter(0L);

        AtomicReference<ScheduledFuture<?>> scheduledTask =
                new AtomicReference<>();

        AtomicBoolean stopped = new AtomicBoolean(false);

        Runnable cancelTask = () -> {
            stopped.set(true);

            ScheduledFuture<?> task = scheduledTask.get();

            if (task != null) {
                task.cancel(false);
            }
        };

        emitter.onCompletion(cancelTask);
        emitter.onTimeout(cancelTask);
        emitter.onError(error -> cancelTask.run());

        Runnable sendUpdate = () -> {
            if (stopped.get()) {
                return;
            }

            try {
                TrackingResponse response =
                        trackingService.getTracking(
                                orderId,
                                requesterId,
                                actorRole
                        );

                if (stopped.get()) {
                    return;
                }

                emitter.send(
                        SseEmitter.event()
                                .name("tracking")
                                .data(response)
                );

            } catch (IOException | IllegalStateException exception) {
                // Client disconnected or SSE response is no longer usable.
                // Do not send a JSON error into the SSE response.
                cancelTask.run();
                emitter.complete();

            } catch (Exception exception) {
                log.error(
                        "Tracking stream failed for order {}",
                        orderId,
                        exception
                );

                cancelTask.run();
                emitter.complete();
            }
        };

        ScheduledFuture<?> task = scheduler.scheduleAtFixedRate(
                sendUpdate,
                0,
                5,
                TimeUnit.SECONDS
        );

        scheduledTask.set(task);

        // Handles the unlikely case where the stream closes
        // before the scheduled task reference is stored.
        if (stopped.get()) {
            task.cancel(false);
        }

        return emitter;
    }

    @PreDestroy
    public void shutdownScheduler() {
        scheduler.shutdownNow();
    }
}
