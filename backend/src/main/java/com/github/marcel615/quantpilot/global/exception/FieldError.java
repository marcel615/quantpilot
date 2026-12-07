package com.github.marcel615.quantpilot.global.exception;

public record FieldError(
    String field,
    String message
) {}
