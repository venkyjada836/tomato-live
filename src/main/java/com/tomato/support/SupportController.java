package com.tomato.support;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/support")
public class SupportController {

    private final SupportService supportService;

    public SupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    @PostMapping("/ask")
    public ResponseEntity<SupportResponse> ask(
            @Valid @RequestBody SupportRequest request,
            Authentication authentication
    ) {

        UUID customerId = UUID.fromString(
                authentication.getName()
        );

        SupportResponse response =
                supportService.answer(customerId, request);

        return ResponseEntity.ok(response);
    }
}
