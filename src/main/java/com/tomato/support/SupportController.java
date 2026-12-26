package com.tomato.support;

import com.tomato.security.CurrentUser;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;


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


        SupportResponse response =
                supportService.answer(CurrentUser.of(authentication), request);

        return ResponseEntity.ok(response);
    }
}
