package com.github.marcel615.quantpilot.auth.controller;

import com.github.marcel615.quantpilot.auth.dto.request.SignUpRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeConfirmRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeRequest;
import com.github.marcel615.quantpilot.auth.dto.response.SignUpResponse;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationCodeResponse;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationTokenResponse;
import com.github.marcel615.quantpilot.auth.service.SignUpService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("postgres")
@RequiredArgsConstructor
@RequestMapping("/api/auth/signup")
public class SignUpController {
    private final SignUpService signUp;

    @PostMapping("/verification-codes")
    public ResponseEntity<VerificationCodeResponse> requestCode(
        @Valid @RequestBody VerificationCodeRequest request,
        HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(signUp.requestCode(request, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/verification-codes/confirm")
    public ResponseEntity<VerificationTokenResponse> confirmCode(
        @Valid @RequestBody VerificationCodeConfirmRequest request
    ) {
        return ResponseEntity.ok(signUp.confirmCode(request));
    }

    @PostMapping
    public ResponseEntity<SignUpResponse> signUp(@Valid @RequestBody SignUpRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(signUp.signUp(request));
    }
}
