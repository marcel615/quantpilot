package com.github.marcel615.quantpilot.global.exception;

import java.util.List;

import lombok.Getter;

@Getter
public class BusinessException extends RuntimeException {
    private final ErrorCode errorCode;
    private final List<FieldError> errors;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, List.of(), null);
    }

    public BusinessException(ErrorCode errorCode, Throwable cause) {
        this(errorCode, List.of(), cause);
    }

    public BusinessException(ErrorCode errorCode, List<FieldError> errors) {
        this(errorCode, errors, null);
    }

    private BusinessException(ErrorCode errorCode, List<FieldError> errors, Throwable cause) {
        super(errorCode.getCode(), cause);
        this.errorCode = errorCode;
        this.errors = List.copyOf(errors);
    }
}
