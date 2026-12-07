package com.github.marcel615.quantpilot.analysis.controller;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.dto.response.AnalysisDemoResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AnalysisDemoController {
    private final AnalyticsClient analytics;

    @GetMapping("/api/dev/analysis-demo")
    public ResponseEntity<AnalysisDemoResponse> analyze() {
        return ResponseEntity.ok(analytics.analyzeDemo());
    }
}
