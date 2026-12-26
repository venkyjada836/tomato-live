package com.tomato.order;

import com.tomato.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    /** A repeated Idempotency-Key returns the first order again, with the same 201. */
    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(orderService.createOrder(
                CurrentUser.of(authentication).id(),
                idempotencyKey,
                request
        ));
    }

    @PostMapping("/{orderId}/status")
    public ResponseEntity<OrderResponse> updateStatus(
            @PathVariable("orderId") UUID orderId,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.of(authentication);
        return ResponseEntity.ok(orderService.updateStatus(
                orderId,
                request.status().trim().toUpperCase(Locale.ROOT),
                user.role(),
                user.id()
        ));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(
            @PathVariable("orderId") UUID orderId,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.of(authentication);
        return ResponseEntity.ok(orderService.getOrder(orderId, user.id(), user.role()));
    }
}
