package com.github.marcel615.quantpilot.auth.controller;

import com.github.marcel615.quantpilot.auth.dto.request.ChangePasswordRequest;
import com.github.marcel615.quantpilot.auth.dto.request.LoginRequest;
import com.github.marcel615.quantpilot.auth.dto.request.UpdateNicknameRequest;
import com.github.marcel615.quantpilot.auth.dto.request.WithdrawalRequest;
import com.github.marcel615.quantpilot.auth.dto.response.CurrentUserResponse;
import com.github.marcel615.quantpilot.auth.service.AccountService;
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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Login, the signed-in user and the changes of their own account. Signing out of the current device is {@code POST /api/auth/logout} of Spring Security. */
@RestController
@Profile("postgres")
// Login sessions exist only in the web application, where Spring Session provides the session store.
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@RequiredArgsConstructor
@RequestMapping("/api/auth")
public class SessionController {
    private final LoginService loginService;
    private final AccountService accountService;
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
            .orElseThrow(() -> accountGone(httpRequest, httpResponse));
    }

    @PatchMapping("/me")
    public ResponseEntity<CurrentUserResponse> changeNickname(
        @AuthenticationPrincipal AuthenticatedUser user,
        @Valid @RequestBody UpdateNicknameRequest request,
        HttpServletRequest httpRequest,
        HttpServletResponse httpResponse
    ) {
        return accountService.changeNickname(user, request.nickname())
            .map(CurrentUserResponse::from)
            .map(ResponseEntity::ok)
            .orElseThrow(() -> accountGone(httpRequest, httpResponse));
    }

    /**
     * Replaces the password. The current device stays signed in under a new session id, and every other device is
     * signed out.
     */
    @PutMapping("/me/password")
    public ResponseEntity<Void> changePassword(
        @AuthenticationPrincipal AuthenticatedUser user,
        @Valid @RequestBody ChangePasswordRequest request,
        HttpServletRequest httpRequest,
        HttpServletResponse httpResponse
    ) {
        if (!accountService.changePassword(user, request)) {
            throw accountGone(httpRequest, httpResponse);
        }
        sessionService.rotateAndEndOthers(user, httpRequest);
        return ResponseEntity.noContent().build();
    }

    /**
     * Deletes the account of the session after the current password is confirmed, then signs it out on every device,
     * this one included.
     */
    @PostMapping("/me/withdrawal")
    public ResponseEntity<Void> withdraw(
        @AuthenticationPrincipal AuthenticatedUser user,
        @Valid @RequestBody WithdrawalRequest request,
        HttpServletRequest httpRequest,
        HttpServletResponse httpResponse
    ) {
        if (!accountService.withdraw(user, request.password())) {
            throw accountGone(httpRequest, httpResponse);
        }
        sessionService.endAll(user, httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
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

    /** The account is gone, so its session must not stay usable. */
    private BusinessException accountGone(HttpServletRequest request, HttpServletResponse response) {
        sessionService.endCurrent(request, response);
        return new BusinessException(ErrorCode.AUTHENTICATION_REQUIRED);
    }
}
