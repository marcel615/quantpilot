package com.github.marcel615.quantpilot.analysis.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class AnalysisConditionsControllerTest {
    private static final String STOCK_HEADER = "symbol,name,currency,sector,industry,exchange,delisted\n";
    private static final String FUND_HEADER = "symbol,name,currency,category_group,category,exchange,delisted\n";
    private static final String VALID = """
            {"symbols":["NVDA","SPY"],
             "period":{"startDate":"2023-12-06","endDate":"2026-01-02"},
             "riskTarget":"MAX_DRAWDOWN",
             "weights":{"mode":"MANUAL","allocations":[
               {"symbol":"NVDA","weightPercent":60.5},{"symbol":"SPY","weightPercent":39.5}]}}
            """;
    private static final String CONFIRMED = """
            {"symbols":["NVDA","SPY"],
             "period":{"startDate":"2023-12-06","endDate":"2026-01-02"},
             "riskTarget":"MAX_DRAWDOWN",
             "weights":{"mode":"MANUAL","allocations":[
               {"symbol":"NVDA","weightPercent":60.5},{"symbol":"SPY","weightPercent":39.5}]}}
            """;
    private static HttpServer catalog;
    private static HttpServer analytics;
    private static final AtomicReference<Reply> reply = new AtomicReference<>();
    private static final AtomicReference<String> received = new AtomicReference<>();
    private static final AtomicReference<Headers> receivedHeaders = new AtomicReference<>();

    private record Reply(
        int status,
        String body
    ) {}

    @Autowired
    private MockMvc mvc;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws IOException {
        catalog = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        catalog.createContext("/database/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                String csv = switch (path) {
                    case "/database/equities/NMS.csv" -> STOCK_HEADER
                        + "NVDA,NVIDIA Corporation,USD,Technology,Semiconductors,NMS,false\n";
                    case "/database/etfs/PCX.csv" -> FUND_HEADER
                        + "SPY,SPDR S&P 500 ETF Trust,USD,Equity,Large Cap,PCX,false\n";
                    default -> path.contains("/etfs/") ? FUND_HEADER : STOCK_HEADER;
                };
                byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        catalog.start();
        registry.add("quantpilot.market-catalog-url",
            () -> "http://127.0.0.1:" + catalog.getAddress().getPort() + "/database");

        analytics = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        analytics.createContext("/portfolio-conditions", exchange -> {
            try (exchange) {
                receivedHeaders.set(exchange.getRequestHeaders());
                received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                Reply current = reply.get();
                byte[] bytes = current.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(current.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        analytics.start();
        registry.add("quantpilot.analysis-demo-url", () -> "http://127.0.0.1:" + analytics.getAddress().getPort());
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

    @BeforeEach
    void reset() {
        reply.set(new Reply(200, CONFIRMED));
        received.set(null);
    }

    private ResultActions submit(String body) throws Exception {
        return mvc.perform(post("/api/analysis/conditions").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void forwardsTheEnteredConditionsToAnalyticsAndReturnsTheConfirmedOnes() throws Exception {
        submit(VALID)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.symbols[0]").value("NVDA"))
            .andExpect(jsonPath("$.period.startDate").value("2023-12-06"))
            .andExpect(jsonPath("$.riskTarget").value("MAX_DRAWDOWN"))
            .andExpect(jsonPath("$.weights.mode").value("MANUAL"))
            .andExpect(jsonPath("$.weights.allocations[1].symbol").value("SPY"))
            .andExpect(jsonPath("$.weights.allocations[1].weightPercent").value(39.5))
            .andExpect(content().string(not(containsString("minimumWeightPercent"))));

        JsonNode forwarded = new ObjectMapper().readTree(received.get());
        assertEquals("NVDA", forwarded.at("/symbols/0").asText());
        assertEquals("2026-01-02", forwarded.at("/period/endDate").asText());
        assertEquals("MAX_DRAWDOWN", forwarded.get("riskTarget").asText());
        assertEquals("60.5", forwarded.at("/weights/allocations/0/weightPercent").asText());
        // The Python service needs a sized body, not a chunked one.
        assertEquals(String.valueOf(received.get().getBytes(StandardCharsets.UTF_8).length),
            receivedHeaders.get().getFirst("Content-Length"));
        assertNull(receivedHeaders.get().getFirst("Transfer-Encoding"));
    }

    @Test
    void rejectsUnsupportedSymbolsAndMergesAnalyticsRuleErrors() throws Exception {
        reply.set(new Reply(422, """
                {"errors":[{"field":"period.endDate","message":"종료일은 오늘 이후일 수 없습니다."}]}
                """));

        submit(VALID.replace("[\"NVDA\",\"SPY\"]", "[\"NVDA\",\"NOPE\"]"))
            .andExpect(status().isBadRequest())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("ANALYSIS_INVALID_CONDITIONS"))
            .andExpect(jsonPath("$.message").value("분석 조건을 확인해 주세요."))
            .andExpect(jsonPath("$.errors.length()").value(2))
            .andExpect(jsonPath("$.errors[0].field").value("symbols"))
            .andExpect(jsonPath("$.errors[0].message").value("지원하지 않는 종목입니다: NOPE"))
            .andExpect(jsonPath("$.errors[1].field").value("period.endDate"));
    }

    @Test
    void relaysAnalyticsRuleViolationsAsBadRequest() throws Exception {
        reply.set(new Reply(422, """
                {"errors":[{"field":"weights.allocations","message":"종목별 비중의 합계는 정확히 100%여야 합니다."}]}
                """));

        submit(VALID)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("weights.allocations"))
            .andExpect(jsonPath("$.errors[0].message").value("종목별 비중의 합계는 정확히 100%여야 합니다."));
    }

    @Test
    void doesNotCallItSuccessWhenSelectionIsMissing() throws Exception {
        reply.set(new Reply(422, """
                {"errors":[{"field":"symbols","message":"분석 대상 종목을 하나 이상 선택하세요."}]}
                """));

        submit("{\"symbols\":[],\"riskTarget\":null}")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("symbols"));
    }

    @Test
    void rejectsUnsupportedSymbolsEvenWhenAnalyticsAcceptsThem() throws Exception {
        submit(VALID.replace("[\"NVDA\",\"SPY\"]", "[\"NVDA\",\"" + "X".repeat(40) + "\"]"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors.length()").value(1))
            .andExpect(jsonPath("$.errors[0].message").value("지원하지 않는 종목입니다: " + "X".repeat(20) + "…"));
    }

    @Test
    void rejectsStringsWhereNumbersAreRequired() throws Exception {
        submit(VALID.replace("\"weightPercent\":60.5", "\"weightPercent\":\"60.5\""))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("body"));
        submit(VALID.replace("\"mode\":\"MANUAL\"", "\"mode\":\"AUTO\",\"minimumWeightPercent\":\"10\""))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("body"));
        assertEquals(null, received.get());
    }

    @Test
    void rejectsUnreadableBodies() throws Exception {
        submit("{not json").andExpect(status().isBadRequest())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(content().json("""
                {"code":"REQUEST_BODY_UNREADABLE","message":"요청 본문의 형식이 올바르지 않습니다.",
                 "errors":[{"field":"body","message":"요청 본문의 형식이 올바르지 않습니다."}]}
                """, JsonCompareMode.STRICT));
        submit("{\"symbols\":\"NVDA\"}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("body"));
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 422})
    void preservesExistingBodyErrorForUnreadableAnalyticsJson(int analyticsStatus) throws Exception {
        reply.set(new Reply(analyticsStatus, "{not json"));

        submit(VALID).andExpect(status().isBadRequest())
            .andExpect(content().json("""
                {"code":"REQUEST_BODY_UNREADABLE","message":"요청 본문의 형식이 올바르지 않습니다.",
                 "errors":[{"field":"body","message":"요청 본문의 형식이 올바르지 않습니다."}]}
                """, JsonCompareMode.STRICT));
    }

    @Test
    void reportsAnalyticsFailuresAndIncompleteAnswersAsBadGateway() throws Exception {
        reply.set(new Reply(500, "{}"));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(content().json("""
                {"code":"ANALYSIS_UNAVAILABLE","message":"분석 서비스를 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.","errors":[]}
                """, JsonCompareMode.STRICT));

        reply.set(new Reply(200, "{\"symbols\":[\"NVDA\",\"SPY\"]}"));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INCOMPLETE_CONDITIONS"));

        reply.set(new Reply(200, CONFIRMED.replace("\"NVDA\",\"SPY\"]", "\"NVDA\"]")));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INCOMPLETE_CONDITIONS"));

        reply.set(new Reply(422, "{}"));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_UNREADABLE_REJECTION"));

        reply.set(new Reply(400, "{\"errors\":[{\"field\":\"body\",\"message\":\"size\"}]}"));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_UNAVAILABLE"));
    }
}
