package com.github.marcel615.quantpilot.global.exception;

import java.util.List;
import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns every failure into the shared {@link ErrorResponse} without leaking internal details. */
@Slf4j
@RestControllerAdvice
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ErrorResponse> businessError(BusinessException exception, HttpServletRequest request) {
        ErrorCode code = exception.getErrorCode();
        if (code.getStatus().is5xxServerError()) {
            logServerFailure(code, exception, request);
        }
        return respond(code.getStatus(), new HttpHeaders(), ErrorResponse.of(code, exception.getErrors()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpectedError(Exception exception, HttpServletRequest request) {
        log.error("Unexpected failure on {} {}", request.getMethod(), request.getRequestURI(), exception);
        ErrorCode code = ErrorCode.INTERNAL_SERVER_ERROR;
        return respond(code.getStatus(), new HttpHeaders(), ErrorResponse.of(code));
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
        HttpMessageNotReadableException exception,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        ErrorCode code = ErrorCode.INVALID_REQUEST_BODY;
        return respond(status, headers, ErrorResponse.of(code, List.of(new FieldError("body", code.getMessage()))));
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(
        MissingServletRequestParameterException exception,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        FieldError error = new FieldError(exception.getParameterName(), "필수 값이 없습니다.");
        return respond(status, headers, ErrorResponse.of(ErrorCode.INVALID_REQUEST, List.of(error)));
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
        TypeMismatchException exception,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        FieldError error = new FieldError(Objects.requireNonNullElse(exception.getPropertyName(), "request"),
            "값의 형식이 올바르지 않습니다.");
        return respond(status, headers, ErrorResponse.of(ErrorCode.INVALID_REQUEST, List.of(error)));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
        Exception exception,
        @Nullable Object body,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        if (status.is5xxServerError()) {
            log.error("Framework failure while handling a request", exception);
        }
        return respond(status, headers, ErrorResponse.of(ErrorCode.forFramework(status)));
    }

    // An expected upstream outage is a warning without a trace; a failure with a cause keeps its trace.
    private static void logServerFailure(ErrorCode code, BusinessException exception, HttpServletRequest request) {
        if (exception.getCause() == null) {
            log.warn("Request {} {} failed with {}", request.getMethod(), request.getRequestURI(), code.getCode());
            return;
        }
        log.error("Request {} {} failed with {}", request.getMethod(), request.getRequestURI(), code.getCode(),
            exception);
    }

    private static <T> ResponseEntity<T> respond(HttpStatusCode status, HttpHeaders headers, T body) {
        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        // Fix the media type so a browser's Accept: text/html still receives the JSON contract.
        responseHeaders.setContentType(MediaType.APPLICATION_JSON);
        return ResponseEntity.status(status).headers(responseHeaders).body(body);
    }
}
