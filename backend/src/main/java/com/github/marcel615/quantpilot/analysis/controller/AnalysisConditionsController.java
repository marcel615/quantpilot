package com.github.marcel615.quantpilot.analysis.controller;

import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.ConfirmedConditions;
import com.github.marcel615.quantpilot.analysis.service.AnalysisConditionsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/analysis/conditions")
public class AnalysisConditionsController {
    private final AnalysisConditionsService conditions;

    @PostMapping
    public ResponseEntity<ConfirmedConditions> confirm(@RequestBody ConditionsRequest request) {
        return ResponseEntity.ok(conditions.confirm(request));
    }
}
