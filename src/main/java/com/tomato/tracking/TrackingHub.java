package com.tomato.tracking;

import com.tomato.order.OrderStateMachine;
import com.tomato.rider.RiderPosition;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

/**
 * Holds the open tracking streams of this instance and pushes to them when
 * something happens. A rider ping reaches the customer without a database read.
 */
@Component
public class TrackingHub {

    private static final Logger log = LoggerFactory.getLogger(TrackingHub.class);

    private static final class Watch {
        final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
        volatile TrackingSnapshot snapshot;
    }

    private final Map<UUID, Watch> watches = new ConcurrentHashMap<>();
    private final TrackingService trackingService;

    // Each order always uses the same single thread, so its events stay in order.
    private final List<ExecutorService> lanes = IntStream.range(0, 8)
            .mapToObj(i -> Executors.newSingleThreadExecutor(
                    Thread.ofPlatform().daemon().name("tracking-" + i).factory()))
            .toList();

    public TrackingHub(TrackingService trackingService) {
        this.trackingService = trackingService;
    }

    public SseEmitter subscribe(UUID orderId) {
        SseEmitter emitter = new SseEmitter(0L);
        emitter.onCompletion(() -> remove(orderId, emitter));
        emitter.onTimeout(() -> remove(orderId, emitter));
        emitter.onError(error -> remove(orderId, emitter));
        watches.compute(orderId, (id, existing) -> {
            Watch watch = existing == null ? new Watch() : existing;
            watch.emitters.add(emitter);
            return watch;
        });
        refresh(orderId);
        return emitter;
    }

    void onMessage(String message) {
        TrackingChannel.Update update = TrackingChannel.Update.parse(message);
        if (update.orderId() != null) {
            if (watches.containsKey(update.orderId())) {
                refresh(update.orderId());
            }
            return;
        }
        RiderPosition position = update.position();
        watches.forEach((orderId, watch) -> {
            TrackingSnapshot snapshot = watch.snapshot;
            if (snapshot != null && position.riderId().equals(snapshot.riderId())) {
                run(orderId, () -> {
                    // Read again: the order may have changed while this waited in line.
                    TrackingSnapshot latest = watch.snapshot;
                    if (position.riderId().equals(latest.riderId())) {
                        send(orderId, watch, trackingService.describe(latest, position));
                    }
                });
            }
        });
    }

    /** Also a heartbeat: it finds closed connections and repairs a missed message. */
    @Scheduled(fixedDelay = 15_000)
    public void refreshAll() {
        watches.keySet().forEach(this::refresh);
    }

    private void refresh(UUID orderId) {
        run(orderId, () -> {
            Watch watch = watches.get(orderId);
            if (watch == null) {
                return;
            }
            TrackingSnapshot snapshot = trackingService.loadSnapshot(orderId);
            watch.snapshot = snapshot;
            send(orderId, watch, trackingService.describe(
                    snapshot, trackingService.findPosition(snapshot)));
            if (OrderStateMachine.isTerminal(snapshot.status())) {
                watch.emitters.forEach(SseEmitter::complete);
                watch.emitters.clear();
                removeIfEmpty(orderId);
            }
        });
    }

    private void send(UUID orderId, Watch watch, TrackingResponse event) {
        for (SseEmitter emitter : watch.emitters) {
            try {
                emitter.send(SseEmitter.event().name("tracking").data(event));
            } catch (IOException | IllegalStateException disconnected) {
                remove(orderId, emitter);
            }
        }
    }

    private void remove(UUID orderId, SseEmitter emitter) {
        Watch watch = watches.get(orderId);
        if (watch != null) {
            watch.emitters.remove(emitter);
            removeIfEmpty(orderId);
        }
    }

    private void removeIfEmpty(UUID orderId) {
        watches.computeIfPresent(orderId,
                (id, watch) -> watch.emitters.isEmpty() ? null : watch);
    }

    private void run(UUID orderId, Runnable task) {
        lanes.get(Math.floorMod(orderId.hashCode(), lanes.size())).execute(() -> {
            try {
                task.run();
            } catch (RuntimeException exception) {
                log.warn("Tracking update failed for order {}", orderId, exception);
            }
        });
    }

    @PreDestroy
    void shutdown() {
        lanes.forEach(ExecutorService::shutdownNow);
    }
}
