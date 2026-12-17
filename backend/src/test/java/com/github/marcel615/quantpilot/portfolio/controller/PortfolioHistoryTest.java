package com.github.marcel615.quantpilot.portfolio.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.marcel615.quantpilot.auth.controller.TestDevice;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// The persistence probe entity of PostgresPersistenceTest is scanned too, so its test-only table must exist.
@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/test-migration")
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
@Testcontainers
@DisplayName("포트폴리오 변경 이력·재분석·사후 성과")
class PortfolioHistoryTest {
    private static final String PASSWORD = "Passw0rd-secret";
    private static final String STOCK_HEADER = "symbol,name,currency,sector,industry,exchange,delisted\n";
    private static final String FUND_HEADER = "symbol,name,currency,category_group,category,exchange,delisted\n";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String PERIOD = "{\"startDate\":\"2025-01-01\",\"endDate\":\"2025-12-31\"}";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17")
        .withUsername("quantpilot");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    private static HttpServer catalog;
    private static HttpServer analytics;
    /** The last body Analytics got per path. */
    private static final Map<String, String> received = new ConcurrentHashMap<>();
    /** The status Analytics answers per path; anything but 200 carries an error body. */
    private static final Map<String, AtomicInteger> statuses = new ConcurrentHashMap<>();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private UUID aliceId;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws IOException {
        catalog = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        catalog.createContext("/database/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                String csv = switch (path) {
                    case "/database/equities/NMS.csv" -> STOCK_HEADER
                        + "NVDA,NVIDIA Corporation,USD,Technology,Semiconductors,NMS,false\n"
                        + "AAPL,Apple Inc,USD,Technology,Hardware,NMS,false\n";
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
        analytics.createContext("/portfolio-recommendations", exchange -> answer(exchange, "/portfolio-recommendations"));
        analytics.createContext("/portfolio-followup", exchange -> answer(exchange, "/portfolio-followup"));
        analytics.start();
        registry.add("quantpilot.analysis-demo-url", () -> "http://127.0.0.1:" + analytics.getAddress().getPort());
        registry.add("quantpilot.analysis-risk-timeout", () -> "8s");
    }

    private static void answer(HttpExchange exchange, String path) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.put(path, body);
            int status = statuses.computeIfAbsent(path, key -> new AtomicInteger(200)).get();
            String reply;
            if (status != 200) {
                reply = "{\"errors\":[{\"field\":\"period\",\"message\":\"안내\"}]}";
            } else if (path.equals("/portfolio-followup")) {
                reply = followUp(JSON.readTree(body)).toString();
            } else {
                reply = recommendations(JSON.readTree(body)).toString();
            }
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    private static ObjectNode metrics(ObjectNode node, String name, double cumulative) {
        ObjectNode metrics = node.putObject(name).put("cumulativeReturn", cumulative).put("annualizedVolatility", 0.2);
        metrics.putObject("maxDrawdown").put("value", 0.1).put("peakDate", "2025-03-03")
            .put("troughDate", "2025-04-04");
        return node;
    }

    private static void difference(ObjectNode node, String name) {
        node.putObject(name).put("cumulativeReturnPoints", 1.0).put("annualizedVolatilityPoints", -1.0)
            .put("maxDrawdownPoints", -1.0);
    }

    private static ObjectNode window(String start, String end, int days) {
        return JSON.createObjectNode().put("startDate", start).put("endDate", end).put("tradingDays", days)
            .put("returnDays", days - 1);
    }

    /** Three proposals that add SPY at 10, 15 and 20% to the weights in the request. */
    private static ObjectNode recommendations(JsonNode request) {
        ObjectNode result = JSON.createObjectNode();
        ObjectNode conditions = result.putObject("conditions");
        conditions.set("symbols", request.get("symbols"));
        conditions.set("period", request.get("period"));
        conditions.put("riskTarget", "MAX_DRAWDOWN");
        conditions.set("weights", request.get("weights"));
        result.put("status", "OK");
        result.set("selectionPeriod", window("2025-01-02", "2025-10-01", 200));
        result.set("validationPeriod", window("2025-10-01", "2025-12-31", 60));
        for (String name : List.of("selectionBase", "validationBase")) {
            ObjectNode base = result.putObject(name);
            ArrayNode positions = base.putArray("positions");
            for (JsonNode allocation : request.get("weights").get("allocations")) {
                positions.addObject().put("symbol", allocation.get("symbol").asText()).put("kind", "ASSET")
                    .put("weightPercent", allocation.get("weightPercent").asDouble());
            }
            metrics(base, "metrics", 0.1);
        }
        ArrayNode pools = result.putArray("pools");
        pools.addObject().put("size", 35).put("available", 30).put("qualified", 3);
        pools.addObject().put("size", 50).put("available", 45).put("qualified", 3);
        ArrayNode list = result.putArray("recommendations");
        String[] profiles = {"RETURN", "BALANCED", "STABILITY"};
        int[] weights = {10, 15, 20};
        for (int index = 0; index < 3; index++) {
            ObjectNode item = list.addObject().put("profile", profiles[index]).put("symbol", "SPY")
                .put("weightPercent", weights[index]).put("returnRank", index + 1).put("drawdownRank", 3 - index);
            item.set("selection", scenario(request, profiles[index], weights[index]));
            item.set("validation", scenario(request, profiles[index], weights[index]));
            ArrayNode longTerm = item.putArray("longTerm");
            longTerm.addObject().put("years", 3).put("cumulativeReturn", 0.2).put("maxDrawdown", 0.1);
            longTerm.addObject().put("years", 5).putNull("cumulativeReturn").putNull("maxDrawdown");
        }
        return result;
    }

    private static ObjectNode scenario(JsonNode request, String name, int weight) {
        ObjectNode item = JSON.createObjectNode().put("name", name).put("type", "CANDIDATE");
        ArrayNode positions = item.putArray("positions");
        ArrayNode cashPositions = JSON.createArrayNode();
        for (JsonNode allocation : request.get("weights").get("allocations")) {
            double scaled = allocation.get("weightPercent").asDouble() * (100 - weight) / 100;
            positions.addObject().put("symbol", allocation.get("symbol").asText()).put("kind", "ASSET")
                .put("weightPercent", scaled);
            cashPositions.addObject().put("symbol", allocation.get("symbol").asText()).put("kind", "ASSET")
                .put("weightPercent", scaled);
        }
        positions.addObject().put("symbol", "SPY").put("kind", "ASSET").put("weightPercent", weight);
        cashPositions.addObject().putNull("symbol").put("kind", "CASH").put("weightPercent", weight);
        metrics(item, "metrics", 0.12);
        difference(item, "versusBase");
        ObjectNode cash = item.putObject("matchedCash").put("cashPercent", weight);
        cash.set("positions", cashPositions);
        metrics(cash, "metrics", 0.08);
        difference(cash, "versusBase");
        difference(item, "versusMatchedCash");
        return item;
    }

    /** A 22-session comparison from 2026-12-01 to 2026-12-30: the changed side is 2 points ahead. */
    private static ObjectNode followUp(JsonNode request) {
        boolean quantity = "QUANTITY".equals(request.get("basis").asText());
        ObjectNode result = JSON.createObjectNode().put("basis", request.get("basis").asText())
            .put("baseDate", "2026-12-01").put("endDate", "2026-12-30")
            .put("endReason", request.get("until").isNull() ? "LATEST" : "NEXT_CHANGE")
            .put("tradingDays", 22).put("returnDays", 21);
        for (String side : List.of("kept", "changed")) {
            JsonNode source = request.get(side.equals("kept") ? "before" : "after");
            ObjectNode node = result.putObject(side);
            ArrayNode positions = node.putArray("positions");
            for (JsonNode position : source) {
                double weight = quantity ? 100.0 / source.size() : position.get("weightPercent").asDouble();
                positions.addObject().put("symbol", position.get("symbol").asText()).put("weightPercent", weight);
            }
            if (quantity) {
                node.put("baseValue", 1000.0).put("endValue", side.equals("kept") ? 1010.0 : 1030.0)
                    .put("profitLoss", side.equals("kept") ? 10.0 : 30.0);
            }
            metrics(node, "metrics", side.equals("kept") ? 0.01 : 0.03);
        }
        difference(result, "difference");
        if (quantity) {
            result.put("netTrade", 100.0);
        }
        ArrayNode values = result.putArray("values");
        for (int day = 0; day < 22; day++) {
            values.addObject().put("date", day == 0 ? "2026-12-01" : day == 21 ? "2026-12-30"
                : "2026-12-%02d".formatted(Math.min(day + 1, 29))).put("kept", 100 + day * 0.05)
                .put("changed", 100 + day * 0.1);
        }
        return result;
    }

    @AfterAll
    static void stop() {
        catalog.stop(0);
        analytics.stop(0);
    }

    @BeforeEach
    void resetState() {
        jdbc.update("delete from quantpilot.users");
        redisTemplate.execute((RedisCallback<Void>) PortfolioHistoryTest::flush);
        received.clear();
        statuses.clear();
        aliceId = users.save(new User("alice@example.com", "앨리스", passwordEncoder.encode(PASSWORD), Instant.now()))
            .getId();
        users.save(new User("bob@example.com", "밥", passwordEncoder.encode(PASSWORD), Instant.now()));
    }

    private static Void flush(RedisConnection connection) {
        connection.serverCommands().flushAll();
        return null;
    }

    // ----- history -----

    @Test
    @DisplayName("저장할 때마다 변경 전후와 사유를 이력으로 남기고 변경이 없는 저장은 남기지 않는다")
    void recordsEveryChange() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String plan = id(create(alice, "PLAN", "성장 계획", plan("NVDA", "60", "AAPL", "40")).andExpect(status().isCreated()));

        history(alice, plan).andExpect(status().isOk())
            .andExpect(jsonPath("$.revisions.length()").value(1))
            .andExpect(jsonPath("$.revisions[0].number").value(1))
            .andExpect(jsonPath("$.revisions[0].reason").value("CREATED"))
            .andExpect(jsonPath("$.revisions[0].first").value(true))
            .andExpect(jsonPath("$.revisions[0].current").value(true))
            .andExpect(jsonPath("$.revisions[0].changes.length()").value(0))
            .andExpect(jsonPath("$.nextBefore").doesNotExist())
            .andExpect(jsonPath("$.reanalyses.length()").value(0));

        // Same name, same weights in another order: nothing to record.
        update(alice, plan, "성장 계획", plan("AAPL", "40", "NVDA", "60"), null, null).andExpect(status().isOk());
        history(alice, plan).andExpect(jsonPath("$.revisions.length()").value(1));

        update(alice, plan, "성장 계획", plan("NVDA", "50", "SPY", "50"), null, "SPY로 분산").andExpect(status().isOk());
        history(alice, plan).andExpect(status().isOk())
            .andExpect(jsonPath("$.revisions.length()").value(2))
            .andExpect(jsonPath("$.revisions[0].number").value(2))
            .andExpect(jsonPath("$.revisions[0].reason").value("EDITED"))
            .andExpect(jsonPath("$.revisions[0].memo").value("SPY로 분산"))
            .andExpect(jsonPath("$.revisions[0].current").value(true))
            .andExpect(jsonPath("$.revisions[1].current").value(false))
            .andExpect(jsonPath("$.revisions[0].changes.length()").value(3))
            .andExpect(jsonPath("$.revisions[0].changes[?(@.symbol=='NVDA')].before.targetWeightPercent").value(60.0))
            .andExpect(jsonPath("$.revisions[0].changes[?(@.symbol=='NVDA')].after.targetWeightPercent").value(50.0))
            .andExpect(jsonPath("$.revisions[0].changes[?(@.symbol=='SPY')].before").value(
                org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.nullValue())))
            .andExpect(jsonPath("$.revisions[0].changes[?(@.symbol=='AAPL')].after").value(
                org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.nullValue())));

        // The past stays as it was when the plan is edited again, and a rename alone is a revision.
        update(alice, plan, "새 이름", plan("NVDA", "50", "SPY", "50"), null, null).andExpect(status().isOk());
        history(alice, plan).andExpect(jsonPath("$.revisions.length()").value(3))
            .andExpect(jsonPath("$.revisions[0].previousName").value("성장 계획"))
            .andExpect(jsonPath("$.revisions[0].name").value("새 이름"))
            .andExpect(jsonPath("$.revisions[1].name").value("성장 계획"))
            .andExpect(jsonPath("$.revisions[2].items.length()").value(2))
            .andExpect(jsonPath("$.portfolio.name").value("새 이름"));
    }

    @Test
    @DisplayName("실제 투자는 거래·리밸런싱·정정 사유와 수량 변경분을 남긴다")
    void actualHoldingsKeepTradeReasons() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String actual = id(create(alice, "ACTUAL", "내 계좌", List.of(held("NVDA", "10", "100"), held("AAPL", "5", "200")))
            .andExpect(status().isCreated()));

        update(alice, actual, "내 계좌", List.of(held("NVDA", "14", "110"), held("SPY", "3", "400")), "TRADE", "분기 매매")
            .andExpect(status().isOk());
        update(alice, actual, "내 계좌", List.of(held("NVDA", "14", "110"), held("SPY", "4", "400")), "REBALANCING", null)
            .andExpect(status().isOk());

        history(alice, actual).andExpect(status().isOk())
            .andExpect(jsonPath("$.revisions.length()").value(3))
            .andExpect(jsonPath("$.revisions[1].reason").value("TRADE"))
            .andExpect(jsonPath("$.revisions[1].memo").value("분기 매매"))
            .andExpect(jsonPath("$.revisions[1].changes.length()").value(3))
            .andExpect(jsonPath("$.revisions[1].changes[?(@.symbol=='NVDA')].before.quantity").value(10.0))
            .andExpect(jsonPath("$.revisions[1].changes[?(@.symbol=='NVDA')].after.quantity").value(14.0))
            .andExpect(jsonPath("$.revisions[0].reason").value("REBALANCING"))
            .andExpect(jsonPath("$.revisions[0].changes.length()").value(1));

        // Reasons that do not fit the portfolio or an overlong memo are refused and nothing is recorded.
        update(alice, actual, "내 계좌", List.of(held("NVDA", "15", "110")), "REANALYSIS", null)
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("reason"));
        update(alice, actual, "내 계좌", List.of(held("NVDA", "15", "110")), "TRADE", "가".repeat(101))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("memo"));
        String plan = id(create(alice, "PLAN", "계획", plan("NVDA", "100")).andExpect(status().isCreated()));
        update(alice, plan, "계획", plan("SPY", "100"), "TRADE", null)
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("reason"));
        history(alice, actual).andExpect(jsonPath("$.revisions.length()").value(3));
    }

    @Test
    @DisplayName("계획을 실제 투자로 전환하면 전환 이력이 남고 이력은 쪽수로 나눠 조회한다")
    void conversionAndPaging() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String plan = id(create(alice, "PLAN", "계획", plan("NVDA", "100")).andExpect(status().isCreated()));
        ResultActions conversion = alice.sendWithToken(post("/api/portfolios/" + plan + "/conversion")
            .contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("holdings", List.of(held("NVDA", "2", "300"))))))
            .andExpect(status().isCreated());
        String name = JSON.readTree(conversion.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
            .get("name").asText();
        String converted = id(conversion);
        history(alice, converted).andExpect(jsonPath("$.revisions[0].reason").value("CONVERTED"))
            .andExpect(jsonPath("$.revisions[0].memo").value("투자 계획 '계획'에서 전환"));

        for (int quantity = 3; quantity <= 6; quantity++) {
            update(alice, converted, name, List.of(held("NVDA", String.valueOf(quantity), "300")), "TRADE", null)
                .andExpect(status().isOk());
        }
        alice.send(get("/api/portfolios/" + converted + "/history?limit=2")).andExpect(status().isOk())
            .andExpect(jsonPath("$.revisions.length()").value(2))
            .andExpect(jsonPath("$.revisions[0].number").value(5))
            .andExpect(jsonPath("$.revisions[1].changes.length()").value(1))
            .andExpect(jsonPath("$.nextBefore").value(4));
        alice.send(get("/api/portfolios/" + converted + "/history?limit=2&before=4")).andExpect(status().isOk())
            .andExpect(jsonPath("$.revisions[0].number").value(3))
            .andExpect(jsonPath("$.revisions[1].number").value(2))
            .andExpect(jsonPath("$.nextBefore").value(2))
            .andExpect(jsonPath("$.reanalyses.length()").value(0));
        alice.send(get("/api/portfolios/" + converted + "/history?limit=2&before=2")).andExpect(status().isOk())
            .andExpect(jsonPath("$.revisions.length()").value(1))
            .andExpect(jsonPath("$.revisions[0].first").value(true))
            .andExpect(jsonPath("$.nextBefore").doesNotExist());
        alice.send(get("/api/portfolios/" + converted + "/history?limit=0")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("limit"));
        alice.send(get("/api/portfolios/" + converted + "/history?limit=51")).andExpect(status().isBadRequest());
        alice.send(get("/api/portfolios/" + converted + "/history?before=0")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("before"));
    }

    @Test
    @DisplayName("이력은 본인만 보고 포트폴리오를 지우면 이력도 함께 지워진다")
    void historyIsPrivateAndDeletedWithThePortfolio() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        TestDevice bob = signedIn("bob@example.com");
        String plan = id(create(alice, "PLAN", "계획", plan("NVDA", "100")).andExpect(status().isCreated()));
        update(alice, plan, "계획", plan("SPY", "100"), null, null).andExpect(status().isOk());

        history(bob, plan).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PORTFOLIO_NOT_FOUND"));
        bob.send(get("/api/portfolios/" + plan + "/revisions/2/follow-up")).andExpect(status().isNotFound());
        bob.sendWithToken(post("/api/portfolios/" + plan + "/reanalyses").contentType(MediaType.APPLICATION_JSON)
            .content(PERIOD)).andExpect(status().isNotFound());
        bob.send(get("/api/portfolios/" + plan + "/reanalyses/pending")).andExpect(status().isNotFound());
        mvc.perform(get("/api/portfolios/" + plan + "/history")).andExpect(status().isUnauthorized());

        assertThat(count("portfolio_revisions")).isEqualTo(2);
        assertThat(count("portfolio_revision_items")).isEqualTo(2);
        alice.sendWithToken(delete("/api/portfolios/" + plan)).andExpect(status().isNoContent());
        assertThat(count("portfolio_revisions")).isZero();
        assertThat(count("portfolio_revision_items")).isZero();
        history(alice, plan).andExpect(status().isNotFound());
    }

    // ----- reanalysis -----

    @Test
    @DisplayName("재분석은 승인 전까지 계획을 바꾸지 않고 승인하면 추천안으로 갱신하며 이력을 남긴다")
    void reanalysisApproval() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String plan = id(create(alice, "PLAN", "계획", plan("NVDA", "60", "AAPL", "40")).andExpect(status().isCreated()));
        alice.send(get("/api/portfolios/" + plan + "/reanalyses/pending")).andExpect(status().isOk())
            .andExpect(jsonPath("$.reanalysis").doesNotExist());

        analyze(alice, plan).andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.baseRevision").value(1))
            .andExpect(jsonPath("$.result.proposals.length()").value(3))
            .andExpect(jsonPath("$.result.proposals[0].profile").value("RETURN"))
            .andExpect(jsonPath("$.result.proposals[0].applicable").value(true))
            .andExpect(jsonPath("$.result.proposals[1].weights[?(@.symbol=='NVDA')].proposedPercent").value(51.0))
            .andExpect(jsonPath("$.result.proposals[1].weights[?(@.symbol=='AAPL')].proposedPercent").value(34.0))
            .andExpect(jsonPath("$.result.proposals[1].weights[?(@.symbol=='SPY')].proposedPercent").value(15.0))
            .andExpect(jsonPath("$.result.current.length()").value(2));
        JsonNode request = JSON.readTree(received.get("/portfolio-recommendations"));
        assertThat(request.get("symbols")).hasSize(2);
        assertThat(request.get("riskTarget").asText()).isEqualTo("MAX_DRAWDOWN");
        assertThat(request.get("weights").get("mode").asText()).isEqualTo("MANUAL");
        assertThat(request.get("period").get("startDate").asText()).isEqualTo("2025-01-01");

        // A second analysis replaces the undecided one.
        String second = JSON.readTree(analyze(alice, plan).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
            .get("id").asText();
        assertThat(count("portfolio_reanalyses")).isEqualTo(1);
        alice.send(get("/api/portfolios/" + plan + "/reanalyses/pending")).andExpect(status().isOk())
            .andExpect(jsonPath("$.reanalysis.id").value(second));
        alice.send(get("/api/portfolios/" + plan)).andExpect(jsonPath("$.items[0].targetWeightPercent").value(60.0));

        // Rejecting keeps the targets.
        decide(alice, plan, second, "REJECT", null).andExpect(status().isOk())
            .andExpect(jsonPath("$.reanalysis.status").value("REJECTED"))
            .andExpect(jsonPath("$.portfolio.items[0].targetWeightPercent").value(60.0));
        history(alice, plan).andExpect(jsonPath("$.revisions.length()").value(1))
            .andExpect(jsonPath("$.reanalyses[0].status").value("REJECTED"));
        decide(alice, plan, second, "REJECT", null).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_REANALYSIS_DECIDED"));

        // Approving applies the chosen proposal and records why the plan changed.
        String third = JSON.readTree(analyze(alice, plan).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
            .get("id").asText();
        decide(alice, plan, third, "APPROVE", null).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("profile"));
        decide(alice, plan, third, "MAYBE", null).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("decision"));
        decide(alice, plan, third, "APPROVE", "BALANCED").andExpect(status().isOk())
            .andExpect(jsonPath("$.reanalysis.status").value("APPROVED"))
            .andExpect(jsonPath("$.reanalysis.chosenProfile").value("BALANCED"))
            .andExpect(jsonPath("$.portfolio.items.length()").value(3));
        alice.send(get("/api/portfolios/" + plan)).andExpect(jsonPath("$.items.length()").value(3));
        history(alice, plan).andExpect(jsonPath("$.revisions.length()").value(2))
            .andExpect(jsonPath("$.revisions[0].reason").value("REANALYSIS"))
            .andExpect(jsonPath("$.revisions[0].reanalysisId").value(third))
            .andExpect(jsonPath("$.revisions[0].changes.length()").value(3))
            .andExpect(jsonPath("$.reanalyses.length()").value(2));
        alice.send(get("/api/portfolios/" + plan + "/reanalyses/" + third)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.result.recommendation.recommendations.length()").value(3));
        alice.send(get("/api/portfolios/" + plan + "/reanalyses/" + UUID.randomUUID())).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_REANALYSIS_NOT_FOUND"));
        alice.send(get("/api/portfolios/" + plan + "/reanalyses/pending")).andExpect(jsonPath("$.reanalysis").doesNotExist());
    }

    @Test
    @DisplayName("재분석한 뒤 계획이 바뀌었으면 승인을 거절한다")
    void staleApprovals() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String plan = id(create(alice, "PLAN", "계획", plan("NVDA", "60", "AAPL", "40")).andExpect(status().isCreated()));
        String stale = JSON.readTree(analyze(alice, plan).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
            .get("id").asText();
        update(alice, plan, "계획", plan("NVDA", "70", "AAPL", "30"), null, null).andExpect(status().isOk());
        decide(alice, plan, stale, "APPROVE", "RETURN").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_CHANGED_SINCE_ANALYSIS"));
        alice.send(get("/api/portfolios/" + plan)).andExpect(jsonPath("$.items[0].targetWeightPercent").value(70.0));
        // Rejecting a stale analysis is still possible: it only closes the question.
        decide(alice, plan, stale, "REJECT", null).andExpect(status().isOk());
    }

    @Test
    @DisplayName("실제 투자는 재분석할 수 없고 분석 서버 오류는 구분해 알린다")
    void reanalysisFailures() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String actual = id(create(alice, "ACTUAL", "계좌", List.of(held("NVDA", "1", "100"))).andExpect(status().isCreated()));
        analyze(alice, actual).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_REANALYSIS_ONLY_PLAN"));

        String plan = id(create(alice, "PLAN", "계획", plan("NVDA", "100")).andExpect(status().isCreated()));
        statuses.put("/portfolio-recommendations", new AtomicInteger(503));
        analyze(alice, plan).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_DATA_SOURCE_UNAVAILABLE"));
        statuses.put("/portfolio-recommendations", new AtomicInteger(422));
        analyze(alice, plan).andExpect(status().isBadRequest());
        assertThat(count("portfolio_reanalyses")).isZero();
        alice.send(get("/api/portfolios/" + plan + "/reanalyses/pending")).andExpect(jsonPath("$.reanalysis").doesNotExist());
    }

    // ----- follow-up performance -----

    @Test
    @DisplayName("투자 계획의 변경을 변경 전 구성 유지와 비교해 다음 변경까지의 기간으로 계산한다")
    void followUpOfAPlan() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String plan = id(create(alice, "PLAN", "계획", plan("NVDA", "60", "AAPL", "40")).andExpect(status().isCreated()));

        alice.send(get("/api/portfolios/" + plan + "/revisions/1/follow-up")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_NO_PREVIOUS_REVISION"));
        alice.send(get("/api/portfolios/" + plan + "/revisions/2/follow-up")).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_REVISION_NOT_FOUND"));

        update(alice, plan, "계획", plan("NVDA", "50", "SPY", "50"), null, null).andExpect(status().isOk());
        alice.send(get("/api/portfolios/" + plan + "/revisions/2/follow-up")).andExpect(status().isOk())
            .andExpect(jsonPath("$.revision").value(2))
            .andExpect(jsonPath("$.until").doesNotExist())
            .andExpect(jsonPath("$.report.basis").value("WEIGHT"))
            .andExpect(jsonPath("$.report.endReason").value("LATEST"))
            .andExpect(jsonPath("$.report.kept.metrics.cumulativeReturn").value(0.01))
            .andExpect(jsonPath("$.report.changed.metrics.cumulativeReturn").value(0.03))
            .andExpect(jsonPath("$.report.values.length()").value(22))
            .andExpect(jsonPath("$.report.netTrade").doesNotExist());
        JsonNode sent = JSON.readTree(received.get("/portfolio-followup"));
        assertThat(sent.get("basis").asText()).isEqualTo("WEIGHT");
        assertThat(sent.get("before")).hasSize(2);
        assertThat(sent.get("before").get(0).get("symbol").asText()).isEqualTo("NVDA");
        assertThat(sent.get("before").get(0).get("weightPercent").decimalValue()).isEqualByComparingTo("60");
        assertThat(sent.get("after").get(1).get("symbol").asText()).isEqualTo("SPY");
        assertThat(sent.get("until").isNull()).isTrue();
        JsonNode second = JSON.readTree(history(alice, plan).andReturn().getResponse().getContentAsString(
            StandardCharsets.UTF_8)).get("revisions").get(0);
        assertThat(Instant.parse(sent.get("changedAt").asText())).isEqualTo(Instant.parse(second.get("createdAt").asText()));

        // Once another revision follows, the comparison stops where it replaced this one.
        update(alice, plan, "계획", plan("NVDA", "40", "SPY", "60"), null, null).andExpect(status().isOk());
        alice.send(get("/api/portfolios/" + plan + "/revisions/2/follow-up")).andExpect(status().isOk())
            .andExpect(jsonPath("$.report.endReason").value("NEXT_CHANGE"))
            .andExpect(jsonPath("$.until").exists());
        JsonNode bounded = JSON.readTree(received.get("/portfolio-followup"));
        JsonNode third = JSON.readTree(history(alice, plan).andReturn().getResponse().getContentAsString(
            StandardCharsets.UTF_8)).get("revisions").get(0);
        assertThat(Instant.parse(bounded.get("until").asText())).isEqualTo(Instant.parse(third.get("createdAt").asText()));
    }

    @Test
    @DisplayName("실제 투자의 변경은 수량 기준으로 계산하고 비교할 수 없는 경우를 안내한다")
    void followUpOfHoldings() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String actual = id(create(alice, "ACTUAL", "계좌", List.of(held("NVDA", "10", "100"))).andExpect(status().isCreated()));
        update(alice, actual, "계좌", List.of(held("NVDA", "10", "100"), held("SPY", "2", "400")), "TRADE", null)
            .andExpect(status().isOk());

        alice.send(get("/api/portfolios/" + actual + "/revisions/2/follow-up")).andExpect(status().isOk())
            .andExpect(jsonPath("$.report.basis").value("QUANTITY"))
            .andExpect(jsonPath("$.report.netTrade").value(100.0))
            .andExpect(jsonPath("$.report.kept.profitLoss").value(10.0))
            .andExpect(jsonPath("$.report.changed.endValue").value(1030.0));
        JsonNode sent = JSON.readTree(received.get("/portfolio-followup"));
        assertThat(sent.get("basis").asText()).isEqualTo("QUANTITY");
        assertThat(sent.get("before").get(0).get("quantity").decimalValue()).isEqualByComparingTo("10");
        assertThat(sent.get("after")).hasSize(2);
        assertThat(sent.get("after").get(1).get("weightPercent")).isNull();

        // Analytics lacks enough history after the change.
        statuses.put("/portfolio-followup", new AtomicInteger(409));
        alice.send(get("/api/portfolios/" + actual + "/revisions/2/follow-up")).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INSUFFICIENT_DATA"));
        statuses.put("/portfolio-followup", new AtomicInteger(503));
        alice.send(get("/api/portfolios/" + actual + "/revisions/2/follow-up")).andExpect(status().isBadGateway())
            .andExpect(jsonPath("$.code").value("ANALYSIS_DATA_SOURCE_UNAVAILABLE"));
        statuses.put("/portfolio-followup", new AtomicInteger(200));

        // A rename alone leaves nothing to compare, so Analytics is not asked.
        update(alice, actual, "새 이름", List.of(held("NVDA", "10", "100"), held("SPY", "2", "400")), null, null)
            .andExpect(status().isOk());
        received.clear();
        alice.send(get("/api/portfolios/" + actual + "/revisions/3/follow-up")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_REVISION_NOT_COMPARABLE"));
        assertThat(received).doesNotContainKey("/portfolio-followup");
    }

    @Test
    @DisplayName("이전 버전에서 올린 포트폴리오는 현재 구성을 첫 이력으로 갖는다")
    void migrationBackfillsABaseline() {
        UUID portfolio = UUID.randomUUID();
        jdbc.update("insert into quantpilot.portfolios (id, user_id, kind, name, created_at, updated_at) "
            + "values (?, ?, 'PLAN', '옛 계획', now(), now())", portfolio, aliceId);
        jdbc.update("insert into quantpilot.portfolio_items (portfolio_id, item_order, symbol, target_weight_percent) "
            + "values (?, 0, 'NVDA', 100)", portfolio);
        // The migration itself ran before this row existed, so run its backfill statements on it.
        jdbc.update("insert into quantpilot.portfolio_revisions (id, portfolio_id, revision_no, reason, name, created_at) "
            + "select gen_random_uuid(), p.id, 1, 'BASELINE', p.name, p.updated_at from quantpilot.portfolios p "
            + "where p.id = ?", portfolio);
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.portfolio_revisions where portfolio_id = ? "
            + "and reason = 'BASELINE'", Integer.class, portfolio)).isEqualTo(1);
    }

    // ----- helpers -----

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from quantpilot." + table, Integer.class);
    }

    private TestDevice signedIn(String email) throws Exception {
        TestDevice device = new TestDevice(mvc, JSON);
        device.login(email, PASSWORD).andExpect(status().isOk());
        return device;
    }

    private static List<Map<String, Object>> plan(String... pairs) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int index = 0; index < pairs.length; index += 2) {
            items.add(Map.of("symbol", pairs[index], "targetWeightPercent", new BigDecimal(pairs[index + 1])));
        }
        return items;
    }

    private static Map<String, Object> held(String symbol, String quantity, String averagePrice) {
        return Map.of("symbol", symbol, "quantity", new BigDecimal(quantity),
            "averagePrice", new BigDecimal(averagePrice));
    }

    private ResultActions create(TestDevice device, String kind, String name, List<Map<String, Object>> items)
        throws Exception {
        return device.sendWithToken(post("/api/portfolios").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("kind", kind, "name", name, "items", items))));
    }

    private ResultActions update(TestDevice device, String id, String name, List<Map<String, Object>> items,
        String reason, String memo) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("name", name, "items", items));
        if (reason != null) {
            body.put("reason", reason);
        }
        if (memo != null) {
            body.put("memo", memo);
        }
        return device.sendWithToken(put("/api/portfolios/" + id).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(body)));
    }

    private ResultActions history(TestDevice device, String id) throws Exception {
        return device.send(get("/api/portfolios/" + id + "/history"));
    }

    private ResultActions analyze(TestDevice device, String id) throws Exception {
        return device.sendWithToken(post("/api/portfolios/" + id + "/reanalyses")
            .contentType(MediaType.APPLICATION_JSON).content(PERIOD));
    }

    private ResultActions decide(TestDevice device, String id, String reanalysis, String decision, String profile)
        throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("decision", decision);
        if (profile != null) {
            body.put("profile", profile);
        }
        return device.sendWithToken(post("/api/portfolios/" + id + "/reanalyses/" + reanalysis + "/decision")
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)));
    }

    private static String id(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
            .get("id").asText();
    }
}
