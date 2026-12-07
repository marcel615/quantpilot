package com.github.marcel615.quantpilot.analysis.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
class PortfolioRiskTimeoutTest {
    private static final String REQUEST = """
            {"symbols":["NVDA"],
             "period":{"startDate":"2023-12-06","endDate":"2026-01-02"},
             "riskTarget":"VOLATILITY",
             "weights":{"mode":"MANUAL","allocations":[{"symbol":"NVDA","weightPercent":100}]}}
            """;
    private static HttpServer catalog;
    private static HttpServer analytics;

    @Autowired
    private MockMvc mvc;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws IOException {
        catalog = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        catalog.createContext("/database/", exchange -> {
            try (exchange) {
                boolean stock = exchange.getRequestURI().getPath().equals("/database/equities/NMS.csv");
                String csv = stock
                    ? "symbol,name,currency,sector,industry,exchange,delisted\n"
                        + "NVDA,NVIDIA Corporation,USD,Technology,Semiconductors,NMS,false\n"
                    : exchange.getRequestURI().getPath().contains("/etfs/")
                        ? "symbol,name,currency,category_group,category,exchange,delisted\n"
                        : "symbol,name,currency,sector,industry,exchange,delisted\n";
                byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        catalog.start();
        registry.add("quantpilot.market-catalog-url",
            () -> "http://127.0.0.1:" + catalog.getAddress().getPort() + "/database");

        analytics = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        analytics.createContext("/portfolio-risk", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                try {
                    Thread.sleep(3_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                exchange.sendResponseHeaders(200, -1);
            } catch (IOException closedByTheClient) {
                // The client gave up waiting, which is what this test provokes.
            }
        });
        analytics.start();
        registry.add("quantpilot.analysis-demo-url", () -> "http://127.0.0.1:" + analytics.getAddress().getPort());
        registry.add("quantpilot.analysis-risk-timeout", () -> "1s");
    }

    @AfterAll
    static void stop() {
        if (catalog != null) {
            catalog.stop(0);
        }
        if (analytics != null) {
            analytics.stop(0);
        }
    }

    @Test
    void reportsAnAnswerThatDoesNotArriveWithinTheConfiguredTimeoutAsAnAnalyticsOutage() throws Exception {
        mvc.perform(post("/api/analysis/risk").contentType(MediaType.APPLICATION_JSON).content(REQUEST))
            .andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_UNAVAILABLE"));
    }
}
