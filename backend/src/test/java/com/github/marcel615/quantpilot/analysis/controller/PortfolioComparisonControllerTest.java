package com.github.marcel615.quantpilot.analysis.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
class PortfolioComparisonControllerTest {
    private static final String STOCK_HEADER = "symbol,name,currency,sector,industry,exchange,delisted\n";
    private static final String FUND_HEADER = "symbol,name,currency,category_group,category,exchange,delisted\n";
    private static final String VALID = """
            {"symbols":["NVDA","SPY"],
             "period":{"startDate":"2023-12-06","endDate":"2026-01-02"},
             "riskTarget":"MAX_DRAWDOWN",
             "weights":{"mode":"MANUAL","allocations":[
               {"symbol":"NVDA","weightPercent":60.5},{"symbol":"SPY","weightPercent":39.5}]},
             "scenarios":[
               {"name":" 후보 편입 ","type":"CANDIDATE","candidates":[{"symbol":"BLNK","weightPercent":10}]},
               {"name":"현금 20%","type":"CASH","cashPercent":20}]}
            """;
    private static final String METRICS = """
            {"cumulativeReturn":0.4,"annualizedVolatility":0.3,
             "maxDrawdown":{"value":0.3,"peakDate":"2024-07-10","troughDate":"2024-08-07"}}
            """;
    private static final String DIFFERENCE = """
            {"cumulativeReturnPoints":1.5,"annualizedVolatilityPoints":-2.0,"maxDrawdownPoints":-3.25}
            """;
    private static final String RESULT = """
            {"conditions":{"symbols":["NVDA","SPY"],
               "period":{"startDate":"2023-12-06","endDate":"2026-01-02"},
               "riskTarget":"MAX_DRAWDOWN",
               "weights":{"mode":"MANUAL","allocations":[
                 {"symbol":"NVDA","weightPercent":60.5},{"symbol":"SPY","weightPercent":39.5}]}},
             "dataPeriod":{"startDate":"2023-12-06","endDate":"2025-12-31","tradingDays":500,"returnDays":499},
             "base":{"positions":[{"symbol":"NVDA","kind":"ASSET","weightPercent":60.5},
                                  {"symbol":"SPY","kind":"ASSET","weightPercent":39.5}],
                     "metrics":%1$s},
             "scenarios":[
               {"name":"후보 편입","type":"CANDIDATE",
                "positions":[{"symbol":"NVDA","kind":"ASSET","weightPercent":54.45},
                             {"symbol":"SPY","kind":"ASSET","weightPercent":35.55},
                             {"symbol":"BLNK","kind":"ASSET","weightPercent":10}],
                "metrics":%1$s,"versusBase":%2$s,
                "matchedCash":{"cashPercent":10,
                  "positions":[{"symbol":"NVDA","kind":"ASSET","weightPercent":54.45},
                               {"symbol":"SPY","kind":"ASSET","weightPercent":35.55},
                               {"symbol":null,"kind":"CASH","weightPercent":10}],
                  "metrics":%1$s,"versusBase":%2$s},
                "versusMatchedCash":%2$s},
               {"name":"현금 20%%","type":"CASH",
                "positions":[{"symbol":"NVDA","kind":"ASSET","weightPercent":48.4},
                             {"symbol":"SPY","kind":"ASSET","weightPercent":31.6},
                             {"symbol":null,"kind":"CASH","weightPercent":20}],
                "metrics":%1$s,"versusBase":%2$s,"matchedCash":null,"versusMatchedCash":null}]}
            """.formatted(METRICS, DIFFERENCE);
    private static HttpServer catalog;
    private static HttpServer analytics;
    private static final AtomicReference<Reply> reply = new AtomicReference<>();
    private static final AtomicReference<String> received = new AtomicReference<>();
    private static final AtomicLong delayMillis = new AtomicLong();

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
                        + "NVDA,NVIDIA Corporation,USD,Technology,Semiconductors,NMS,false\n"
                        + "BLNK,Blank Sector Inc,USD,,Software,NMS,false\n";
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
        com.sun.net.httpserver.HttpHandler handler = exchange -> {
            try (exchange) {
                received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                try {
                    Thread.sleep(delayMillis.get());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                Reply current = reply.get();
                byte[] bytes = current.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(current.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        };
        analytics.createContext("/portfolio-comparison", handler);
        analytics.createContext("/portfolio-recommendations", handler);
        analytics.start();
        registry.add("quantpilot.analysis-demo-url", () -> "http://127.0.0.1:" + analytics.getAddress().getPort());
        registry.add("quantpilot.analysis-risk-timeout", () -> "8s");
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
        reply.set(new Reply(200, RESULT));
        received.set(null);
        delayMillis.set(0);
    }

    private ResultActions recommend(String body) throws Exception {
        return mvc.perform(post("/api/analysis/recommendations").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void forwardsProfileComparisonsAndRejectsIncompleteRecommendations() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode comparison = mapper.readTree(RESULT);
        String body = comparison.get("conditions").toString();
        ObjectNode report = mapper.createObjectNode();
        report.set("conditions", comparison.get("conditions"));
        report.put("status", "OK");
        report.set("selectionBase", comparison.get("base"));
        report.set("validationBase", comparison.get("base"));
        report.set("selectionPeriod", comparison.get("dataPeriod"));
        report.set("validationPeriod", mapper.readTree("""
            {"startDate":"2025-12-31","endDate":"2026-01-02","tradingDays":3,"returnDays":2}
            """));
        report.set("pools", mapper.readTree("""
            [{"size":35,"available":30,"qualified":1},{"size":50,"available":45,"qualified":1}]
            """));
        ArrayNode recommendations = report.putArray("recommendations");
        for (String profile : List.of("RETURN", "BALANCED", "STABILITY")) {
            ObjectNode item = recommendations.addObject().put("profile", profile)
                .put("symbol", "BLNK").put("weightPercent", 10).put("returnRank", 1).put("drawdownRank", 1);
            ObjectNode candidate = comparison.at("/scenarios/0").deepCopy();
            item.set("selection", candidate.put("name", profile));
            item.putNull("validation");
            item.set("longTerm", mapper.readTree("""
                [{"years":3,"cumulativeReturn":0.2,"maxDrawdown":0.1},
                 {"years":5,"cumulativeReturn":null,"maxDrawdown":null}]
                """));
        }
        reply.set(new Reply(200, report.toString()));
        recommend(body).andExpect(status().isOk())
            .andExpect(jsonPath("$.recommendations.length()").value(3))
            .andExpect(jsonPath("$.recommendations[1].selection.matchedCash.cashPercent").value(10));
        assertEquals(mapper.readTree(body), mapper.readTree(received.get()));

        recommendations.remove(0);
        reply.set(new Reply(200, report.toString()));
        recommend(body).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INCOMPLETE_RESULT"));
        reply.set(new Reply(503, "{}"));
        recommend(body).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_DATA_SOURCE_UNAVAILABLE"));
        recommend(body.replace("NVDA", "UNSUPPORTED")).andExpect(status().isBadRequest());
    }

    private ResultActions submit(String body) throws Exception {
        return mvc.perform(post("/api/analysis/comparison").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void comparesEveryScenarioAndForwardsTheRequestToAnalytics() throws Exception {
        submit(VALID)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.dataPeriod.returnDays").value(499))
            .andExpect(jsonPath("$.base.metrics.maxDrawdown.value").value(0.3))
            .andExpect(jsonPath("$.scenarios.length()").value(2))
            .andExpect(jsonPath("$.scenarios[0].matchedCash.cashPercent").value(10))
            .andExpect(jsonPath("$.scenarios[0].versusMatchedCash.maxDrawdownPoints").value(-3.25))
            .andExpect(jsonPath("$.scenarios[1].matchedCash").doesNotExist())
            .andExpect(jsonPath("$.scenarios[1].positions[2].kind").value("CASH"));

        JsonNode forwarded = new ObjectMapper().readTree(received.get());
        assertEquals("MAX_DRAWDOWN", forwarded.get("riskTarget").asText());
        assertEquals("BLNK", forwarded.at("/scenarios/0/candidates/0/symbol").asText());
        assertEquals("20", forwarded.at("/scenarios/1/cashPercent").asText());
        assertTrue(forwarded.at("/scenarios/1/candidates").isMissingNode());
        assertTrue(forwarded.at("/scenarios/0/cashPercent").isMissingNode());
    }

    @Test
    void waitsLongerForPricesThanAnOrdinaryAnalyticsCall() throws Exception {
        delayMillis.set(3_500);

        submit(VALID).andExpect(status().isOk());
    }

    @Test
    void rejectsUnsupportedSymbolsOfEveryPortfolioWithoutCallingAnalytics() throws Exception {
        submit("""
                {"symbols":["NVDA","NOPE"],
                 "period":{"startDate":"2023-12-06","endDate":"2026-01-02"},
                 "riskTarget":"MAX_DRAWDOWN",
                 "weights":{"mode":"MANUAL","allocations":[
                   {"symbol":"NVDA","weightPercent":60.5},{"symbol":"NOPE","weightPercent":39.5}]},
                 "scenarios":[
                   {"name":"후보","type":"CANDIDATE","candidates":[{"symbol":"ZZZZ","weightPercent":10}]},
                   {"name":"직접","type":"CUSTOM","allocations":[{"symbol":"QQQQ","weightPercent":100}]}]}
                """)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INVALID_CONDITIONS"))
            .andExpect(jsonPath("$.errors.length()").value(3))
            .andExpect(jsonPath("$.errors[0].field").value("symbols"))
            .andExpect(jsonPath("$.errors[0].message").value("지원하지 않는 종목입니다: NOPE"))
            .andExpect(jsonPath("$.errors[1].field").value("scenarios[0].candidates"))
            .andExpect(jsonPath("$.errors[1].message").value("지원하지 않는 종목입니다: ZZZZ"))
            .andExpect(jsonPath("$.errors[2].field").value("scenarios[1].allocations"));

        assertNull(received.get());
    }

    @Test
    void relaysAnalyticsRuleViolationsAsBadRequest() throws Exception {
        reply.set(new Reply(422, """
                {"errors":[{"field":"scenarios[1].cashPercent","message":"현금 비중은 100% 미만이어야 합니다."}]}
                """));

        submit(VALID)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INVALID_CONDITIONS"))
            .andExpect(jsonPath("$.errors[0].field").value("scenarios[1].cashPercent"));
    }

    @Test
    void reportsMissingPricesAsInsufficientDataWithTheCandidateField() throws Exception {
        reply.set(new Reply(409, """
                {"errors":[{"field":"scenarios[0].candidates[0].symbol","message":"BLNK: 2024-03-01 포함 2개 거래일의 가격이 없어 분석할 수 없습니다."}]}
                """));

        submit(VALID)
            .andExpect(status().isUnprocessableEntity())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("ANALYSIS_INSUFFICIENT_DATA"))
            .andExpect(jsonPath("$.errors[0].field").value("scenarios[0].candidates[0].symbol"));
    }

    @Test
    void reportsAnUnavailablePriceProviderApartFromAnAnalyticsOutage() throws Exception {
        reply.set(new Reply(503, "{\"errors\":[{\"field\":\"body\",\"message\":\"시세 공급원을 사용할 수 없습니다.\"}]}"));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(content().json("""
                {"code":"ANALYSIS_DATA_SOURCE_UNAVAILABLE","message":"시세 공급원을 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.","errors":[]}
                """, JsonCompareMode.STRICT));

        reply.set(new Reply(500, "{}"));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_UNAVAILABLE"));
    }

    @Test
    void reportsIncompleteAnswersAsBadGateway() throws Exception {
        reply.set(new Reply(200, "{\"conditions\":null}"));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INCOMPLETE_RESULT"));

        // A scenario missing, renamed, or without the cash split a candidate needs.
        for (UnaryOperator<ObjectNode> damage : List.<UnaryOperator<ObjectNode>>of(
            root -> {
                ((ArrayNode) root.get("scenarios")).remove(1);
                return root;
            },
            root -> {
                ((ObjectNode) root.get("scenarios").get(1)).put("name", "다른 이름");
                return root;
            },
            root -> {
                ((ObjectNode) root.get("scenarios").get(0)).putNull("versusMatchedCash");
                return root;
            },
            root -> {
                ((ObjectNode) root.get("scenarios").get(1)).set("matchedCash", root.get("scenarios").get(0).get("matchedCash"));
                return root;
            })) {
            reply.set(new Reply(200, damage.apply((ObjectNode) new ObjectMapper().readTree(RESULT)).toString()));
            submit(VALID).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("ANALYSIS_INCOMPLETE_RESULT"));
        }
    }

    @Test
    void acceptsTheTrimmedNameAnalyticsAnswersWithAndLeavesNullEntriesToAnalytics() throws Exception {
        submit(VALID.replace("\" 후보 편입 \"", "\"\u00a0후보 편입\u00a0\"")).andExpect(status().isOk());

        reply.set(new Reply(422, """
                {"errors":[{"field":"scenarios[0]","message":"비교 조합은 객체여야 합니다."}]}
                """));
        submit(VALID.replaceAll("(?s)\"scenarios\":.*", "\"scenarios\":[null]}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("scenarios[0]"));
        submit(VALID.replace("{\"symbol\":\"BLNK\",\"weightPercent\":10}", "{\"symbol\":null,\"weightPercent\":10}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INVALID_CONDITIONS"));
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 409, 422})
    void reportsUnreadableAnalyticsJsonAsBadGateway(int analyticsStatus) throws Exception {
        reply.set(new Reply(analyticsStatus, "{not json"));

        submit(VALID).andExpect(status().isBadGateway());
    }

    @Test
    void rejectsUnreadableRequestBodies() throws Exception {
        submit("{not json").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("REQUEST_BODY_UNREADABLE"));

        assertNull(received.get());
    }
}
