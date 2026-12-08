package com.github.marcel615.quantpilot.auth.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CsrfController {
    /** Issues the {@code XSRF-TOKEN} cookie, whose value the client sends back in the {@code X-XSRF-TOKEN} header. */
    @GetMapping("/api/auth/csrf")
    public ResponseEntity<Void> issueCsrfToken(CsrfToken csrfToken) {
        csrfToken.getToken();
        return ResponseEntity.noContent().build();
    }
}
