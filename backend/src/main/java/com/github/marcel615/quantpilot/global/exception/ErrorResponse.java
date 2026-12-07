package com.github.marcel615.quantpilot.global.exception;

import java.util.List;

public record ErrorResponse(
    List<FieldError> errors
) {
    public record FieldError(
        String field,
        String message
    ) {}
}
