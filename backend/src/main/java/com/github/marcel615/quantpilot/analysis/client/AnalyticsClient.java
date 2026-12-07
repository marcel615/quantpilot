package com.github.marcel615.quantpilot.analysis.client;

import java.net.http.HttpClient;
import java.time.Duration;

import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.AnalysisDemoResponse;
import com.github.marcel615.quantpilot.analysis.dto.response.ConditionErrors;
import com.github.marcel615.quantpilot.analysis.dto.response.ConfirmedConditions;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** Short-timeout HTTP client for the Python analytics service. */
@Component
public class AnalyticsClient {
    private final RestClient client;
    private final ObjectMapper json;

    public AnalyticsClient(RestClient.Builder builder, ObjectMapper json, @Value("${quantpilot.analysis-demo-url}") String analyticsUrl) {
        var httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        this.json = json;
        client = builder.baseUrl(analyticsUrl).requestFactory(requestFactory).build();
    }

    public AnalysisDemoResponse analyzeDemo() {
        try {
            AnalysisDemoResponse result = client.get().uri("/analysis-demo").retrieve().body(AnalysisDemoResponse.class);
            if (result != null && result.cumulativeReturn() != null && result.maximumDrawdown() != null) {
                return result;
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Incomplete analysis result");
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Analysis unavailable", exception);
        }
    }

    public ConditionsOutcome confirm(ConditionsRequest request) {
        try {
            // Send a sized body: the Python server does not read chunked requests.
            byte[] body = json.writeValueAsBytes(request);
            return client.post().uri("/portfolio-conditions").contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((clientRequest, response) -> {
                    if (response.getStatusCode().value() == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
                        ConditionErrors rejection = response.bodyTo(ConditionErrors.class);
                        if (rejection == null || rejection.errors() == null || rejection.errors().isEmpty()) {
                            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unreadable rejection");
                        }
                        return new ConditionsOutcome(null, rejection);
                    }
                    if (response.getStatusCode().is2xxSuccessful()) {
                        return new ConditionsOutcome(response.bodyTo(ConfirmedConditions.class), null);
                    }
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Analysis unavailable");
                });
        } catch (RestClientException | JsonProcessingException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Analysis unavailable", exception);
        }
    }

    public record ConditionsOutcome(ConfirmedConditions confirmed, ConditionErrors rejection) {}
}
