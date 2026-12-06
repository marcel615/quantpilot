package com.github.marcel615.quantpilot;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@RestController
class AnalysisDemoController {
    private final RestClient analytics;

    AnalysisDemoController(AnalyticsClient client) {
        analytics = client.rest();
    }

    @GetMapping("/api/dev/analysis-demo")
    AnalysisDemo analyze() {
        try {
            var result = analytics.get().uri("/analysis-demo").retrieve().body(AnalysisDemo.class);
            if (result != null && result.cumulativeReturn() != null && result.maximumDrawdown() != null) {
                return result;
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Incomplete analysis result");
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Analysis unavailable", exception);
        }
    }

    record AnalysisDemo(Double cumulativeReturn, Double maximumDrawdown) {}
}
