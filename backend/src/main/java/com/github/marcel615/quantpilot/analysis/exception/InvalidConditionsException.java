package com.github.marcel615.quantpilot.analysis.exception;

import java.util.List;

import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.ErrorResponse.FieldError;
import lombok.Getter;

@Getter
public final class InvalidConditionsException extends BusinessException {
    private final List<FieldError> errors;

    public InvalidConditionsException(List<FieldError> errors) {
        super(ErrorCode.INVALID_CONDITIONS);
        this.errors = errors;
    }
}
