package com.github.marcel615.quantpilot.analysis.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class AnalysisDemoControllerTest {
    private static HttpServer analytics;
    private static volatile String response;

    @Autowired
    private MockMvc mvc;

    @DynamicPropertySource
    static void configureAnalytics(DynamicPropertyRegistry registry) throws IOException {
        analytics = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        analytics.createContext("/analysis-demo", exchange -> {
            try (exchange) {
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        analytics.start();
        registry.add("quantpilot.analysis-demo-url", () -> "http://127.0.0.1:" + analytics.getAddress().getPort());
    }

    @AfterAll
    static void stopAnalytics() {
        if (analytics != null) {
            analytics.stop(0);
        }
    }

    @Test
    void returnsAnalysisMetrics() throws Exception {
        response = """
                {"cumulativeReturn":0.1,"maximumDrawdown":0.25}
                """;
        mvc.perform(get("/api/dev/analysis-demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cumulativeReturn").value(0.1))
                .andExpect(jsonPath("$.maximumDrawdown").value(0.25));
    }

    @Test
    void rejectsIncompleteAnalysisMetrics() throws Exception {
        response = """
                {"cumulativeReturn":0.1}
                """;
        mvc.perform(get("/api/dev/analysis-demo"))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("ANALYSIS_INCOMPLETE_RESULT"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }
}
