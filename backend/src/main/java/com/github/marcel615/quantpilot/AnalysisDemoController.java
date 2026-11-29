package com.github.marcel615.quantpilot;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@RestController
class AnalysisDemoController {
    private final RestClient analytics;

    AnalysisDemoController(RestClient.Builder builder, @Value("${quantpilot.analysis-demo-url}") String analyticsUrl) {
        var httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        analytics = builder.baseUrl(analyticsUrl).requestFactory(requestFactory).build();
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
