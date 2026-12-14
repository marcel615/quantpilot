package com.github.marcel615.quantpilot.auth.controller;

import com.github.marcel615.quantpilot.auth.service.AccountGoneException;
import com.github.marcel615.quantpilot.auth.service.SessionService;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Ends the session whose account is gone before answering 401, so the session is not usable again. */
@RestControllerAdvice
@Profile("postgres")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class AccountGoneHandler {
    private final SessionService sessions;

    @ExceptionHandler(AccountGoneException.class)
    public ResponseEntity<ErrorResponse> handle(HttpServletRequest request, HttpServletResponse response) {
        sessions.endCurrent(request, response);
        ErrorCode code = ErrorCode.AUTHENTICATION_REQUIRED;
        return ResponseEntity.status(code.getStatus()).contentType(MediaType.APPLICATION_JSON)
            .body(ErrorResponse.of(code));
    }
}
