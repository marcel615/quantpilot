package com.github.marcel615.quantpilot.global.exception;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Turns every failure into the shared {@link ErrorResponse} without leaking internal details.
 *
 * <p>Every response fixes {@code application/json} so a browser's {@code Accept: text/html} still receives the JSON
 * contract.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusinessException(BusinessException exception,
        HttpServletRequest request) {
        ErrorCode code = exception.getErrorCode();
        if (code.getStatus().is5xxServerError()) {
            logServerFailure(code, exception, request);
        }
        return ResponseEntity.status(code.getStatus())
            .contentType(MediaType.APPLICATION_JSON)
            .body(ErrorResponse.of(code, exception.getErrors()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody() {
        ErrorCode code = ErrorCode.INVALID_REQUEST_BODY;
        return ResponseEntity.status(code.getStatus())
            .contentType(MediaType.APPLICATION_JSON)
            .body(ErrorResponse.of(code, List.of(new FieldError("body", code.getMessage()))));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleInvalidArguments(MethodArgumentNotValidException exception) {
        ErrorCode code = ErrorCode.INVALID_REQUEST;
        List<FieldError> errors = exception.getBindingResult().getFieldErrors().stream()
            .map(error -> new FieldError(error.getField(), Objects.requireNonNullElse(error.getDefaultMessage(),
                "값을 확인해 주세요.")))
            .sorted(Comparator.comparing(FieldError::field).thenComparing(FieldError::message))
            .distinct()
            .toList();
        return ResponseEntity.status(code.getStatus())
            .contentType(MediaType.APPLICATION_JSON)
            .body(ErrorResponse.of(code, errors));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleMissingParameter(MissingServletRequestParameterException exception) {
        return invalidRequest(new FieldError(exception.getParameterName(), "필수 값이 없습니다."));
    }

    @ExceptionHandler(TypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(TypeMismatchException exception) {
        return invalidRequest(new FieldError(Objects.requireNonNullElse(exception.getPropertyName(), "request"),
            "값의 형식이 올바르지 않습니다."));
    }

    /**
     * Keeps the status and the headers, such as {@code Allow} and {@code Accept}, that the web framework chose for
     * routing, content negotiation, binding and {@code ResponseStatusException} failures. Every listed type implements
     * {@link org.springframework.web.ErrorResponse}.
     */
    @ExceptionHandler({
        HttpRequestMethodNotSupportedException.class,
        HttpMediaTypeException.class,
        NoResourceFoundException.class,
        NoHandlerFoundException.class,
        ServletRequestBindingException.class,
        ErrorResponseException.class
    })
    public ResponseEntity<ErrorResponse> handleFrameworkException(Exception exception, HttpServletRequest request) {
        org.springframework.web.ErrorResponse framework = (org.springframework.web.ErrorResponse) exception;
        HttpStatusCode status = framework.getStatusCode();
        if (status.is5xxServerError()) {
            log.error("Framework failure on {} {}", request.getMethod(), request.getRequestURI(), exception);
        }
        return ResponseEntity.status(status)
            .headers(framework.getHeaders())
            .contentType(MediaType.APPLICATION_JSON)
            .body(ErrorResponse.of(ErrorCode.forFramework(status)));
    }

    /**
     * Leaves login and permission failures to the security filters, which answer 401 or 403, instead of letting the
     * handler of unexpected failures turn them into 500.
     */
    @ExceptionHandler({AuthenticationException.class, AccessDeniedException.class})
    public void rethrowSecurityException(RuntimeException exception) {
        throw exception;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpectedException(Exception exception, HttpServletRequest request) {
        log.error("Unexpected failure on {} {}", request.getMethod(), request.getRequestURI(), exception);
        ErrorCode code = ErrorCode.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(code.getStatus())
            .contentType(MediaType.APPLICATION_JSON)
            .body(ErrorResponse.of(code));
    }

    private static ResponseEntity<ErrorResponse> invalidRequest(FieldError error) {
        ErrorCode code = ErrorCode.INVALID_REQUEST;
        return ResponseEntity.status(code.getStatus())
            .contentType(MediaType.APPLICATION_JSON)
            .body(ErrorResponse.of(code, List.of(error)));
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
}
