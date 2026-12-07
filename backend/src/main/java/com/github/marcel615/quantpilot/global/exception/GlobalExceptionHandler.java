package com.github.marcel615.quantpilot.global.exception;

import java.io.IOException;
import java.util.List;

import com.github.marcel615.quantpilot.analysis.exception.InvalidConditionsException;
import com.github.marcel615.quantpilot.global.exception.ErrorResponse.FieldError;
import com.github.marcel615.quantpilot.market.exception.MarketCatalogUnavailableException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class GlobalExceptionHandler {
    @ExceptionHandler
    ResponseEntity<ErrorResponse> invalidConditions(InvalidConditionsException exception) {
        return ResponseEntity.status(exception.getErrorCode().getStatus())
            .body(new ErrorResponse(exception.getErrors()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> unreadableBody() {
        ErrorCode code = ErrorCode.UNREADABLE_CONDITIONS;
        return ResponseEntity.status(code.getStatus())
            .body(new ErrorResponse(List.of(new FieldError("body", code.getMessage()))));
    }

    @ExceptionHandler
    ResponseEntity<Void> catalogUnavailable(MarketCatalogUnavailableException exception) {
        return ResponseEntity.status(exception.getErrorCode().getStatus()).build();
    }

    @ExceptionHandler
    void businessError(BusinessException exception, HttpServletResponse response) throws IOException {
        // Keep the servlet error dispatch used by the existing market and analytics endpoints.
        ErrorCode code = exception.getErrorCode();
        response.sendError(code.getStatus().value(), code.getMessage());
    }
}
