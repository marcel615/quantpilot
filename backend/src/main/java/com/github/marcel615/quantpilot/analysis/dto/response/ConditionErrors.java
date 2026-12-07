package com.github.marcel615.quantpilot.analysis.dto.response;

import java.util.List;

public record ConditionErrors(List<FieldError> errors) {
    public record FieldError(String field, String message) {}
}
