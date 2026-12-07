package com.github.marcel615.quantpilot.analysis.client;

import java.net.http.HttpClient;
import java.time.Duration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.AnalysisDemoResponse;
import com.github.marcel615.quantpilot.analysis.dto.response.ConditionErrors;
import com.github.marcel615.quantpilot.analysis.dto.response.ConfirmedConditions;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Short-timeout HTTP client for the Python analytics service. */
@Component
public class AnalyticsClient {
    private final RestClient client;
    private final ObjectMapper json;

    public AnalyticsClient(RestClient.Builder builder, ObjectMapper json, @Value("${quantpilot.analysis-demo-url}") String analyticsUrl) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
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
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT);
        } catch (RestClientException exception) {
            throw new BusinessException(ErrorCode.ANALYTICS_UNAVAILABLE, exception);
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
                            throw new BusinessException(ErrorCode.UNREADABLE_ANALYTICS_REJECTION);
                        }
                        return new ConditionsOutcome(null, rejection);
                    }
                    if (response.getStatusCode().is2xxSuccessful()) {
                        return new ConditionsOutcome(response.bodyTo(ConfirmedConditions.class), null);
                    }
                    throw new BusinessException(ErrorCode.ANALYTICS_UNAVAILABLE);
                });
        } catch (RestClientException | JsonProcessingException exception) {
            // Analysis conditions already expose unreadable upstream JSON as a body error.
            if (exception.getCause() instanceof HttpMessageNotReadableException unreadable) {
                throw unreadable;
            }
            throw new BusinessException(ErrorCode.ANALYTICS_UNAVAILABLE, exception);
        }
    }

    public record ConditionsOutcome(
        ConfirmedConditions confirmed,
        ConditionErrors rejection
    ) {}
}
