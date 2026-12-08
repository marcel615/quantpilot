package com.github.marcel615.quantpilot.auth.controller;

import com.github.marcel615.quantpilot.auth.dto.request.LoginRequest;
import com.github.marcel615.quantpilot.auth.dto.response.CurrentUserResponse;
import com.github.marcel615.quantpilot.auth.service.LoginService;
import com.github.marcel615.quantpilot.auth.service.SessionService;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Login and the signed-in user. Signing out of the current device is {@code POST /api/auth/logout} of Spring Security. */
@RestController
@Profile("postgres")
// Login sessions exist only in the web application, where Spring Session provides the session store.
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@RequiredArgsConstructor
@RequestMapping("/api/auth")
public class SessionController {
    private final LoginService loginService;
    private final SessionService sessionService;

    @PostMapping("/login")
    public ResponseEntity<CurrentUserResponse> login(
        @Valid @RequestBody LoginRequest request,
        HttpServletRequest httpRequest,
        HttpServletResponse httpResponse
    ) {
        AuthenticatedUser user = loginService.authenticate(request, httpRequest.getRemoteAddr());
        CurrentUserResponse body = loginService.findUser(user)
            .map(CurrentUserResponse::from)
            .orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_FAILED));
        sessionService.start(user, request.rememberMe(), httpRequest, httpResponse);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/me")
    public ResponseEntity<CurrentUserResponse> me(
        @AuthenticationPrincipal AuthenticatedUser user,
        HttpServletRequest httpRequest,
        HttpServletResponse httpResponse
    ) {
        return loginService.findUser(user)
            .map(CurrentUserResponse::from)
            .map(ResponseEntity::ok)
            .orElseGet(() -> {
                // The account is gone, so its session must not stay usable.
                sessionService.endCurrent(httpRequest, httpResponse);
                throw new BusinessException(ErrorCode.AUTHENTICATION_REQUIRED);
            });
    }

    @PostMapping("/logout-all")
    public ResponseEntity<Void> logoutAll(
        @AuthenticationPrincipal AuthenticatedUser user,
        HttpServletRequest httpRequest,
        HttpServletResponse httpResponse
    ) {
        sessionService.endAll(user, httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }
}
