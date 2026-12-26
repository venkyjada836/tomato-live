
package com.tomato.order;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request,
            Authentication authentication
    ) {
        UUID customerId = UUID.fromString(authentication.getName());

        OrderResponse response = orderService.createOrder(
                customerId,
                idempotencyKey,
                request
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @PostMapping("/{orderId}/status")
    public ResponseEntity<OrderResponse> updateStatus(
            @PathVariable UUID orderId,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            Authentication authentication
    ) {
        String actorRole = authentication.getAuthorities()
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "User role not found"
                ))
                .getAuthority()
                .replace("ROLE_", "");

        UUID actorId = UUID.fromString(authentication.getName());

        OrderResponse response = orderService.updateStatus(
                orderId,
                request.status().toUpperCase(),
                actorRole,
                actorId
        );

        return ResponseEntity.ok(response);
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(
            @PathVariable UUID orderId,
            Authentication authentication
    ) {
        String actorRole = authentication.getAuthorities()
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "User role not found"
                ))
                .getAuthority()
                .replace("ROLE_", "");

        UUID requesterId = UUID.fromString(authentication.getName());

        OrderResponse response = orderService.getOrder(
                orderId,
                requesterId,
                actorRole
        );

        return ResponseEntity.ok(response);
    }
}
