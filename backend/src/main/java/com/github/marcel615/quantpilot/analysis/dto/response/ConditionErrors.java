package com.github.marcel615.quantpilot.analysis.dto.response;

import java.util.List;

import com.github.marcel615.quantpilot.global.exception.ErrorResponse.FieldError;

public record ConditionErrors(
    List<FieldError> errors
) {}
