package com.github.marcel615.quantpilot.global.exception;

import java.util.List;

/** The one JSON body of every API error. The HTTP status is carried by the response itself. */
public record ErrorResponse(
    String code,
    String message,
    List<FieldError> errors
) {
    public static ErrorResponse of(ErrorCode errorCode) {
        return of(errorCode, List.of());
    }

    public static ErrorResponse of(ErrorCode errorCode, List<FieldError> errors) {
        return new ErrorResponse(errorCode.getCode(), errorCode.getMessage(), errors);
    }
}
