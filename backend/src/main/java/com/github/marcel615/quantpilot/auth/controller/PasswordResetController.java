package com.github.marcel615.quantpilot.auth.controller;

import com.github.marcel615.quantpilot.auth.dto.request.PasswordResetRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeConfirmRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeRequest;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationCodeResponse;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationTokenResponse;
import com.github.marcel615.quantpilot.auth.service.PasswordResetService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Password reset for someone who cannot sign in. It neither reads nor creates a session. */
@RestController
@Profile("postgres")
// A reset ends the login sessions, which exist only in the web application.
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@RequiredArgsConstructor
@RequestMapping("/api/auth/password-reset")
public class PasswordResetController {
    private final PasswordResetService passwordReset;

    @PostMapping("/verification-codes")
    public ResponseEntity<VerificationCodeResponse> requestCode(
        @Valid @RequestBody VerificationCodeRequest request,
        HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(passwordReset.requestCode(request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/verification-codes/confirm")
    public ResponseEntity<VerificationTokenResponse> confirmCode(
        @Valid @RequestBody VerificationCodeConfirmRequest request
    ) {
        return ResponseEntity.ok(passwordReset.confirmCode(request));
    }

    @PostMapping
    public ResponseEntity<Void> reset(@Valid @RequestBody PasswordResetRequest request) {
        passwordReset.reset(request);
        return ResponseEntity.noContent().build();
    }
}
