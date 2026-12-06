package com.github.marcel615.quantpilot;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Short-timeout HTTP client for the Python analytics service. */
@Component
class AnalyticsClient {
    private final RestClient client;

    AnalyticsClient(RestClient.Builder builder, @Value("${quantpilot.analysis-demo-url}") String analyticsUrl) {
        var httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        client = builder.baseUrl(analyticsUrl).requestFactory(requestFactory).build();
    }

    RestClient rest() {
        return client;
    }
}
