package com.tomato.ops;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/** Delay reasons for the operations team. Admin only. */
@RestController
@RequestMapping("/api/ops")
public class OpsController {

    private final DelayService delayService;

    public OpsController(DelayService delayService) {
        this.delayService = delayService;
    }

    @GetMapping("/delays")
    public Map<String, Object> delays(
            @RequestParam(name = "limit", defaultValue = "100") int limit
    ) {
        List<DelayReport> delays = delayService.openDelays(Math.max(1, Math.min(limit, 500)));
        Map<DelayReason, Long> byReason = delays.stream().collect(Collectors.groupingBy(
                DelayReport::reason, TreeMap::new, Collectors.counting()));
        return Map.of("by_reason", byReason, "orders", delays);
    }

    @GetMapping("/orders/{orderId}/delay")
    public DelayReport delay(@PathVariable("orderId") UUID orderId) {
        return delayService.report(orderId);
    }
}
