package com.github.marcel615.quantpilot.analysis.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
class PortfolioRiskControllerTest {
    private static final String STOCK_HEADER = "symbol,name,currency,sector,industry,exchange,delisted\n";
    private static final String FUND_HEADER = "symbol,name,currency,category_group,category,exchange,delisted\n";
    private static final String VALID = """
            {"symbols":["NVDA","SPY"],
             "period":{"startDate":"2023-12-06","endDate":"2026-01-02"},
             "riskTarget":"MAX_DRAWDOWN",
             "weights":{"mode":"MANUAL","allocations":[
               {"symbol":"NVDA","weightPercent":60.5},{"symbol":"SPY","weightPercent":39.5}]}}
            """;
    private static final String RESULT = """
            {"conditions":{"symbols":["NVDA","SPY"],
               "period":{"startDate":"2023-12-06","endDate":"2026-01-02"},
               "riskTarget":"MAX_DRAWDOWN",
               "weights":{"mode":"MANUAL","allocations":[
                 {"symbol":"NVDA","weightPercent":60.5},{"symbol":"SPY","weightPercent":39.5}]}},
             "dataPeriod":{"startDate":"2023-12-06","endDate":"2025-12-31","tradingDays":500,"returnDays":499},
             "portfolio":{"cumulativeReturn":0.42,"dailyVolatility":0.02,"annualizedVolatility":0.32,
               "maxDrawdown":{"value":0.31,"peakDate":"2024-07-10","troughDate":"2024-08-07"}},
             "crashDays":{"boundary":-0.021,"count":50,"averageReturn":-0.03,"worstReturn":-0.09,"worstDate":"2024-08-05"},
             "coDecline":{"days":90,"ratio":0.18},
             "holdings":[
               {"symbol":"NVDA","weightPercent":60.5,"sector":"Technology","cumulativeReturn":1.1,
                "annualizedVolatility":0.5,"maxDrawdown":0.37,"crashDayAverageReturn":-0.04,"crashDayDeclineRatio":0.9},
               {"symbol":"SPY","weightPercent":39.5,"sector":"Equity","cumulativeReturn":0.3,
                "annualizedVolatility":0.16,"maxDrawdown":0.19,"crashDayAverageReturn":-0.02,"crashDayDeclineRatio":0.8}],
             "correlation":{"symbols":["NVDA","SPY"],"matrix":[[1.0,0.7],[0.7,1.0]],"averagePairwise":0.7},
             "sectorConcentration":{"sectors":[{"sector":"Technology","weightPercent":60.5},
               {"sector":"Equity","weightPercent":39.5}],
               "largestSector":{"sector":"Technology","weightPercent":60.5},"herfindahlIndex":0.52}}
            """;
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
        analytics.createContext("/portfolio-risk", exchange -> {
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
        });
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

    private ResultActions submit(String body) throws Exception {
        return mvc.perform(post("/api/analysis/risk").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void returnsTheMetricsAndSendsAnalyticsTheConditionsWithCatalogSectors() throws Exception {
        submit(VALID)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.dataPeriod.returnDays").value(499))
            .andExpect(jsonPath("$.portfolio.maxDrawdown.value").value(0.31))
            .andExpect(jsonPath("$.crashDays.count").value(50))
            .andExpect(jsonPath("$.coDecline.ratio").value(0.18))
            .andExpect(jsonPath("$.holdings[1].symbol").value("SPY"))
            .andExpect(jsonPath("$.correlation.matrix[0][1]").value(0.7))
            .andExpect(jsonPath("$.sectorConcentration.largestSector.sector").value("Technology"));

        JsonNode forwarded = new ObjectMapper().readTree(received.get());
        assertEquals("MAX_DRAWDOWN", forwarded.get("riskTarget").asText());
        assertEquals("60.5", forwarded.at("/weights/allocations/0/weightPercent").asText());
        assertEquals("Technology", forwarded.at("/sectors/NVDA").asText());
        assertEquals("Equity", forwarded.at("/sectors/SPY").asText());
    }

    @Test
    void leavesOutTheSectorOfASymbolThatHasNone() throws Exception {
        reply.set(new Reply(200, RESULT.replace("\"NVDA\"", "\"BLNK\"")));

        submit(VALID.replace("\"NVDA\"", "\"BLNK\"")).andExpect(status().isOk());

        JsonNode sectors = new ObjectMapper().readTree(received.get()).get("sectors");
        assertEquals(1, sectors.size());
        assertNull(sectors.get("BLNK"));
    }

    @Test
    void waitsLongerForPricesThanAnOrdinaryAnalyticsCall() throws Exception {
        delayMillis.set(3_500);

        submit(VALID).andExpect(status().isOk());
    }

    @Test
    void rejectsUnsupportedSymbolsWithoutCallingAnalytics() throws Exception {
        submit(VALID.replace("[\"NVDA\",\"SPY\"]", "[\"NVDA\",\"NOPE\"]"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INVALID_CONDITIONS"))
            .andExpect(jsonPath("$.errors.length()").value(1))
            .andExpect(jsonPath("$.errors[0].message").value("지원하지 않는 종목입니다: NOPE"));

        assertNull(received.get());
    }

    @Test
    void relaysAnalyticsRuleViolationsAsBadRequest() throws Exception {
        reply.set(new Reply(422, """
                {"errors":[{"field":"period.endDate","message":"종료일은 오늘 이후일 수 없습니다."}]}
                """));

        submit(VALID)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INVALID_CONDITIONS"))
            .andExpect(jsonPath("$.errors[0].field").value("period.endDate"));
    }

    @Test
    void reportsMissingPricesAsInsufficientDataWithTheSymbolsAndPeriod() throws Exception {
        reply.set(new Reply(409, """
                {"errors":[{"field":"symbols[1]","message":"SPY: 2024-03-01 포함 2개 거래일의 가격이 없어 분석할 수 없습니다."}]}
                """));

        submit(VALID)
            .andExpect(status().isUnprocessableEntity())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("ANALYSIS_INSUFFICIENT_DATA"))
            .andExpect(jsonPath("$.errors[0].field").value("symbols[1]"))
            .andExpect(jsonPath("$.errors[0].message").value("SPY: 2024-03-01 포함 2개 거래일의 가격이 없어 분석할 수 없습니다."));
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

        reply.set(new Reply(200, RESULT.replace("\"matrix\":[[1.0,0.7],[0.7,1.0]]", "\"matrix\":[[1.0,0.7]]")));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INCOMPLETE_RESULT"));

        reply.set(new Reply(200, RESULT.replace("\"symbol\":\"SPY\",\"weightPercent\":39.5,\"sector\"",
            "\"symbol\":\"QQQ\",\"weightPercent\":39.5,\"sector\"")));
        submit(VALID).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INCOMPLETE_RESULT"));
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
