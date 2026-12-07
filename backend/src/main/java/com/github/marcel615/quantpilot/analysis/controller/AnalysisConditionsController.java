package com.github.marcel615.quantpilot.analysis.controller;

import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.ConditionErrors;
import com.github.marcel615.quantpilot.analysis.dto.response.ConditionErrors.FieldError;
import com.github.marcel615.quantpilot.analysis.dto.response.ConfirmedConditions;
import com.github.marcel615.quantpilot.analysis.service.AnalysisConditionsService;
import com.github.marcel615.quantpilot.analysis.service.AnalysisConditionsService.InvalidConditions;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analysis/conditions")
class AnalysisConditionsController {
    private final AnalysisConditionsService conditions;

    AnalysisConditionsController(AnalysisConditionsService conditions) {
        this.conditions = conditions;
    }

    @PostMapping
    ConfirmedConditions confirm(@RequestBody ConditionsRequest request) {
        return conditions.confirm(request);
    }

    @ExceptionHandler(InvalidConditions.class)
    ResponseEntity<ConditionErrors> invalid(InvalidConditions exception) {
        return ResponseEntity.badRequest().body(new ConditionErrors(exception.errors()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ConditionErrors> unreadable() {
        return ResponseEntity.badRequest()
            .body(new ConditionErrors(List.of(new FieldError("body", "요청 본문의 형식이 올바르지 않습니다."))));
    }

    @ExceptionHandler(MarketCatalog.Unavailable.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    void catalogUnavailable() {}
}
