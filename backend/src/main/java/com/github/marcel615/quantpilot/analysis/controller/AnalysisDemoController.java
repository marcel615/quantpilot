package com.github.marcel615.quantpilot.analysis.controller;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.dto.response.AnalysisDemoResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AnalysisDemoController {
    private final AnalyticsClient analytics;

    AnalysisDemoController(AnalyticsClient analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/api/dev/analysis-demo")
    AnalysisDemoResponse analyze() {
        return analytics.analyzeDemo();
    }
}
