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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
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
@DisplayName("관심 종목과 포트폴리오")
class PersonalPortfolioTest {
    private static final String PASSWORD = "Passw0rd-secret";
    private static final String STOCK_HEADER = "symbol,name,currency,sector,industry,exchange,delisted\n";
    private static final String FUND_HEADER = "symbol,name,currency,category_group,category,exchange,delisted\n";
    private static final ObjectMapper JSON = new ObjectMapper();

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
    private static final AtomicInteger comparisonStatus = new AtomicInteger(200);
    private static final AtomicBoolean hideQuotes = new AtomicBoolean(false);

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
    private UUID bobId;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws IOException {
        catalog = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        catalog.createContext("/database/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                String csv = switch (path) {
                    case "/database/equities/NMS.csv" -> STOCK_HEADER
                        + "NVDA,NVIDIA Corporation,USD,Technology,Semiconductors,NMS,false\n"
                        + "AAPL,Apple Inc,USD,Technology,Hardware,NMS,false\n"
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
        analytics.createContext("/holdings-valuation", exchange -> answer(exchange, "/holdings-valuation"));
        analytics.createContext("/portfolio-comparison", exchange -> answer(exchange, "/portfolio-comparison"));
        analytics.start();
        registry.add("quantpilot.analysis-demo-url", () -> "http://127.0.0.1:" + analytics.getAddress().getPort());
        registry.add("quantpilot.analysis-risk-timeout", () -> "8s");
    }

    private static void answer(HttpExchange exchange, String path) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.put(path, body);
            int status = 200;
            String reply;
            if (path.equals("/holdings-valuation")) {
                reply = valuation(JSON.readTree(body)).toString();
            } else {
                status = comparisonStatus.get();
                reply = status == 200 ? comparison(JSON.readTree(body)).toString()
                    : "{\"errors\":[{\"field\":\"scenarios[0].candidates[0].symbol\","
                        + "\"message\":\"기존 조합에 있는 종목입니다.\"}]}";
            }
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    /** A close of 100 for every symbol, so the value of a holding is its quantity times 100. */
    private static ObjectNode valuation(JsonNode request) {
        ObjectNode result = JSON.createObjectNode().put("asOf", "2026-12-11").put("currency", "USD");
        ArrayNode portfolios = result.putArray("portfolios");
        Map<String, Double> merged = new LinkedHashMap<>();
        for (JsonNode portfolio : request.get("portfolios")) {
            ObjectNode node = portfolios.addObject().put("id", portfolio.get("id").asText())
                .put("name", portfolio.get("name").asText());
            double total = 0;
            ArrayNode holdings = node.putArray("holdings");
            for (JsonNode holding : portfolio.get("holdings")) {
                double value = holding.get("quantity").asDouble() * 100;
                total += value;
                merged.merge(holding.get("symbol").asText(), value, Double::sum);
                holdings.addObject().put("symbol", holding.get("symbol").asText()).put("marketValue", value);
            }
            node.putObject("totals").put("marketValue", total).put("cost", total).put("pricedCost", total)
                .put("unrealizedPnl", 0).put("returnPercent", 0);
            node.putArray("sectors");
            node.putObject("concentration");
            node.putArray("unpriced");
        }
        ObjectNode consolidated = result.putObject("consolidated");
        double all = merged.values().stream().mapToDouble(Double::doubleValue).sum();
        consolidated.putObject("totals").put("marketValue", all).put("cost", all).put("pricedCost", all)
            .put("unrealizedPnl", 0).put("returnPercent", 0);
        ArrayNode holdings = consolidated.putArray("holdings");
        ArrayNode allocations = consolidated.putArray("analysisAllocations");
        ArrayNode unpriced = consolidated.putArray("unpriced");
        int index = 0;
        for (Map.Entry<String, Double> entry : merged.entrySet()) {
            holdings.addObject().put("symbol", entry.getKey()).put("marketValue", entry.getValue());
            allocations.addObject().put("symbol", entry.getKey())
                .put("weightPercent", Math.round(entry.getValue() / all * 10000) / 100.0);
            if (hideQuotes.get() && index == merged.size() - 1) {
                unpriced.add(entry.getKey());
            }
            index++;
        }
        if (hideQuotes.get()) {
            consolidated.remove("analysisAllocations");
        }
        consolidated.putArray("sectors");
        consolidated.putObject("concentration");
        return result;
    }

    private static ObjectNode comparison(JsonNode request) {
        ObjectNode result = JSON.createObjectNode();
        ObjectNode conditions = result.putObject("conditions");
        conditions.set("symbols", request.get("symbols"));
        conditions.set("period", request.get("period"));
        conditions.put("riskTarget", "MAX_DRAWDOWN");
        conditions.set("weights", request.get("weights"));
        result.putObject("dataPeriod").put("startDate", "2025-01-02").put("endDate", "2025-12-31")
            .put("tradingDays", 250).put("returnDays", 249);
        ObjectNode base = result.putObject("base");
        ArrayNode positions = base.putArray("positions");
        for (JsonNode allocation : request.get("weights").get("allocations")) {
            positions.addObject().put("symbol", allocation.get("symbol").asText()).put("kind", "ASSET")
                .put("weightPercent", allocation.get("weightPercent").asDouble());
        }
        metrics(base);
        JsonNode scenario = request.get("scenarios").get(0);
        ObjectNode item = result.putArray("scenarios").addObject();
        item.put("name", scenario.get("name").asText()).put("type", "CANDIDATE");
        item.set("positions", positions.deepCopy());
        metrics(item);
        difference(item, "versusBase");
        ObjectNode cash = item.putObject("matchedCash").put("cashPercent", 10);
        cash.set("positions", positions.deepCopy());
        metrics(cash);
        difference(cash, "versusBase");
        difference(item, "versusMatchedCash");
        return result;
    }

    private static void metrics(ObjectNode node) {
        ObjectNode metrics = node.putObject("metrics").put("cumulativeReturn", 0.1).put("annualizedVolatility", 0.2);
        metrics.putObject("maxDrawdown").put("value", 0.1).put("peakDate", "2025-03-03")
            .put("troughDate", "2025-04-04");
    }

    private static void difference(ObjectNode node, String name) {
        node.putObject(name).put("cumulativeReturnPoints", 1.0).put("annualizedVolatilityPoints", -1.0)
            .put("maxDrawdownPoints", -1.0);
    }

    @AfterAll
    static void stop() {
        catalog.stop(0);
        analytics.stop(0);
    }

    @BeforeEach
    void resetState() {
        jdbc.update("delete from quantpilot.users");
        redisTemplate.execute((RedisCallback<Void>) PersonalPortfolioTest::flush);
        received.clear();
        comparisonStatus.set(200);
        hideQuotes.set(false);
        aliceId = users.save(new User("alice@example.com", "앨리스", passwordEncoder.encode(PASSWORD), Instant.now()))
            .getId();
        bobId = users.save(new User("bob@example.com", "밥", passwordEncoder.encode(PASSWORD), Instant.now()))
            .getId();
    }

    private static Void flush(RedisConnection connection) {
        connection.serverCommands().flushAll();
        return null;
    }

    // ----- watchlist -----

    @Test
    @DisplayName("관심 종목을 등록·조회·해제하고 사용자마다 따로 보관한다")
    void watchlistIsPerUser() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        TestDevice bob = signedIn("bob@example.com");

        addToWatchlist(alice, "NVDA").andExpect(status().isCreated())
            .andExpect(jsonPath("$.symbol").value("NVDA"))
            .andExpect(jsonPath("$.name").value("NVIDIA Corporation"));
        addToWatchlist(alice, "SPY").andExpect(status().isCreated());

        alice.send(get("/api/watchlist")).andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(2))
            .andExpect(jsonPath("$.items[0].symbol").value("SPY"))
            .andExpect(jsonPath("$.items[1].symbol").value("NVDA"));
        bob.send(get("/api/watchlist")).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));

        bob.sendWithToken(delete("/api/watchlist/NVDA")).andExpect(status().isNoContent());
        alice.send(get("/api/watchlist")).andExpect(jsonPath("$.items.length()").value(2));
        alice.sendWithToken(delete("/api/watchlist/NVDA")).andExpect(status().isNoContent());
        alice.sendWithToken(delete("/api/watchlist/NVDA")).andExpect(status().isNoContent());
        alice.send(get("/api/watchlist")).andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    @DisplayName("중복 등록·미지원 종목·잘못된 입력·한도를 구분해 거절한다")
    void watchlistRejections() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        addToWatchlist(alice, "NVDA").andExpect(status().isCreated());

        addToWatchlist(alice, "NVDA").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("WATCHLIST_ALREADY_REGISTERED"));
        addToWatchlist(alice, "ZZZZ").andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("MARKET_INSTRUMENT_NOT_FOUND"));
        addToWatchlist(alice, "nvda; drop").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("symbol"));
        alice.sendWithToken(delete("/api/watchlist/bad%20symbol")).andExpect(status().isBadRequest());

        for (int index = 0; index < 99; index++) {
            jdbc.update("insert into quantpilot.watchlist_items values (?, ?, now())", aliceId, "X" + index);
        }
        addToWatchlist(alice, "SPY").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("WATCHLIST_LIMIT_EXCEEDED"));
    }

    @Test
    @DisplayName("같은 종목을 동시에 등록해도 한 번만 저장한다")
    void concurrentAddsStoreOnce() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int index = 0; index < 6; index++) {
                results.add(pool.submit(() -> addToWatchlist(alice, "AAPL").andReturn().getResponse().getStatus()));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).filteredOn(code -> code == 201).hasSize(1);
            assertThat(statuses).filteredOn(code -> code == 409).hasSize(5);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.watchlist_items", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("로그인하지 않으면 401, CSRF 토큰이 없으면 403이다")
    void personalApisNeedLoginAndCsrf() throws Exception {
        TestDevice anonymous = new TestDevice(mvc, JSON);
        for (String path : List.of("/api/watchlist", "/api/portfolios", "/api/portfolios/performance")) {
            anonymous.send(get(path)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        }
        anonymous.sendWithToken(post("/api/watchlist").contentType(MediaType.APPLICATION_JSON).content("{\"symbol\":\"NVDA\"}"))
            .andExpect(status().isUnauthorized());

        TestDevice alice = signedIn("alice@example.com");
        mvc.perform(post("/api/watchlist").contentType(MediaType.APPLICATION_JSON).content("{\"symbol\":\"NVDA\"}")
                .cookie(alice.cookie("SESSION")))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("AUTH_CSRF_INVALID"));
        mvc.perform(post("/api/portfolios/inclusion-comparison").contentType(MediaType.APPLICATION_JSON)
                .content("{}").cookie(alice.cookie("SESSION")))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.watchlist_items", Integer.class)).isZero();
    }

    @Test
    @DisplayName("계정이 사라진 세션은 개인 데이터를 쓰지 못하고 세션이 끝난다")
    void aSessionOfADeletedAccountIsEnded() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        jdbc.update("delete from quantpilot.users where id = ?", aliceId);

        addToWatchlist(alice, "NVDA").andExpect(status().isUnauthorized());

        alice.me().andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.watchlist_items", Integer.class)).isZero();
    }

    @Test
    @DisplayName("계정이 사라진 세션의 관심 종목 등록은 미지원 티커여도 먼저 401이다")
    void deletedAccountIsAnsweredFirstOnWatchlistAdd() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        jdbc.update("delete from quantpilot.users where id = ?", aliceId);

        addToWatchlist(alice, "ZZZZ").andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));

        alice.me().andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("계정이 사라진 세션의 포트폴리오 생성은 입력이 잘못되어도 먼저 401이다")
    void deletedAccountIsAnsweredFirstOnPortfolioCreate() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        jdbc.update("delete from quantpilot.users where id = ?", aliceId);

        createPlan(alice, " ", plan("ZZZZ", "10")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));

        alice.me().andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("계정이 사라진 세션의 편입 비교는 입력이 잘못되어도 먼저 401이다")
    void deletedAccountIsAnsweredFirstOnInclusionComparison() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        jdbc.update("delete from quantpilot.users where id = ?", aliceId);

        postComparison(alice, comparisonBody("[]")).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));

        alice.me().andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("화면이 보여 주는 계정과 세션의 계정이 다르면 아무것도 읽거나 쓰지 않고 409다")
    void aRequestForAnotherAccountThanTheSessionsIsRefused() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String other = UUID.randomUUID().toString();

        alice.sendWithToken(post("/api/watchlist").contentType(MediaType.APPLICATION_JSON)
                .content("{\"symbol\":\"NVDA\"}").header("X-QuantPilot-Account", other))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_CHANGED"));
        alice.send(get("/api/portfolios").header("X-QuantPilot-Account", other))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_CHANGED"));
        createPlanAs(alice, other).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.watchlist_items", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.portfolios", Integer.class)).isZero();

        // The same account named, or none named, is answered as usual.
        alice.sendWithToken(post("/api/watchlist").contentType(MediaType.APPLICATION_JSON)
                .content("{\"symbol\":\"NVDA\"}").header("X-QuantPilot-Account", aliceId.toString()))
            .andExpect(status().isCreated());
        alice.send(get("/api/portfolios").header("X-QuantPilot-Account", aliceId.toString().toUpperCase()))
            .andExpect(status().isOk());
        alice.send(get("/api/portfolios")).andExpect(status().isOk());
    }

    private ResultActions createPlanAs(TestDevice device, String account) throws Exception {
        return device.sendWithToken(post("/api/portfolios").contentType(MediaType.APPLICATION_JSON)
            .content("{\"kind\":\"PLAN\",\"name\":\"x\",\"items\":[{\"symbol\":\"NVDA\",\"targetWeightPercent\":100}]}")
            .header("X-QuantPilot-Account", account));
    }

    // ----- portfolios -----

    @Test
    @DisplayName("투자 계획과 실제 투자를 만들고 조회·수정·삭제한다")
    void portfolioLifecycle() throws Exception {
        TestDevice alice = signedIn("alice@example.com");

        String planId = id(createPlan(alice, "성장 계획", plan("NVDA", "60.50", "SPY", "39.50"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.kind").value("PLAN"))
            .andExpect(jsonPath("$.items[0].symbol").value("NVDA"))
            .andExpect(jsonPath("$.items[0].targetWeightPercent").value(60.5))
            .andExpect(jsonPath("$.items[0].quantity").doesNotExist()));
        String actualId = id(createActual(alice, "연금 계좌", held("SPY", "10.5", "400.1234"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.kind").value("ACTUAL"))
            .andExpect(jsonPath("$.items[0].quantity").value(10.5))
            .andExpect(jsonPath("$.items[0].averagePrice").value(400.1234)));

        alice.send(get("/api/portfolios")).andExpect(status().isOk())
            .andExpect(jsonPath("$.portfolios.length()").value(2))
            .andExpect(jsonPath("$.portfolios[0].id").value(planId))
            .andExpect(jsonPath("$.portfolios[1].id").value(actualId));

        update(alice, planId, "성장 계획 2", plan("SPY", "50", "AAPL", "30", "NVDA", "20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("성장 계획 2"))
            .andExpect(jsonPath("$.items[0].symbol").value("SPY"))
            .andExpect(jsonPath("$.items[2].symbol").value("NVDA"));
        // Reversing a stored list must not trip the unique symbol constraint of the table.
        update(alice, planId, "성장 계획 2", plan("NVDA", "20", "AAPL", "30", "SPY", "50"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].symbol").value("NVDA"));
        alice.send(get("/api/portfolios/" + planId)).andExpect(jsonPath("$.items.length()").value(3));

        alice.sendWithToken(delete("/api/portfolios/" + actualId)).andExpect(status().isNoContent());
        alice.send(get("/api/portfolios/" + actualId)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_NOT_FOUND"));
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.portfolio_items", Integer.class)).isEqualTo(3);
    }

    @Test
    @DisplayName("입력 위반은 필드별로 거절하고 아무것도 저장하지 않는다")
    void portfolioInputIsValidated() throws Exception {
        TestDevice alice = signedIn("alice@example.com");

        createPlan(alice, "합계 부족", plan("NVDA", "60", "SPY", "30")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
            .andExpect(jsonPath("$.errors[0].field").value("items"));
        createPlan(alice, " ", plan("NVDA", "100")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("name"));
        createPlan(alice, "가".repeat(41), plan("NVDA", "100")).andExpect(status().isBadRequest());
        createPlan(alice, "중복", plan("NVDA", "50", "NVDA", "50")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("items[1].symbol"));
        createPlan(alice, "미지원", plan("ZZZZ", "100")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("items[0].symbol"));
        createPlan(alice, "소수", plan("NVDA", "33.333", "SPY", "66.667")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("items[0].targetWeightPercent"));
        createActual(alice, "수량 없음", Map.of("symbol", "NVDA", "averagePrice", 10)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("items[0].quantity"));
        createActual(alice, "음수", held("NVDA", "-1", "10")).andExpect(status().isBadRequest());
        createActual(alice, "자릿수", held("NVDA", "1000000000.00000001", "10")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("items[0].quantity"));
        createActual(alice, "비중 섞임", Map.of("symbol", "NVDA", "quantity", 1, "averagePrice", 1,
            "targetWeightPercent", 100)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("items[0].targetWeightPercent"));
        alice.sendWithToken(post("/api/portfolios").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"OTHER\",\"name\":\"x\",\"items\":[]}"))
            .andExpect(status().isBadRequest());
        alice.sendWithToken(post("/api/portfolios").contentType(MediaType.APPLICATION_JSON).content("{\"kind\":"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("REQUEST_BODY_UNREADABLE"));

        assertThat(jdbc.queryForObject("select count(*) from quantpilot.portfolios", Integer.class)).isZero();

        // Fifteen significant digits are kept exactly, so the smallest quantity and a large one are both saved as typed.
        createActual(alice, "열다섯 자리", held("NVDA", "1000000.12345678", "10")).andExpect(status().isCreated())
            .andExpect(jsonPath("$.items[0].quantity").value(1000000.12345678));
        createActual(alice, "아주 작은 수량", held("SPY", "0.00000001", "100")).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("이름은 사용자 안에서 대소문자와 상관없이 유일하고 개수는 20개까지다")
    void namesAreUniqueAndCountIsLimited() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        TestDevice bob = signedIn("bob@example.com");
        createPlan(alice, "Core", plan("NVDA", "100")).andExpect(status().isCreated());

        createPlan(alice, "CORE", plan("SPY", "100")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_NAME_TAKEN"));
        createActual(alice, "core", held("SPY", "1", "1")).andExpect(status().isConflict());
        createPlan(bob, "Core", plan("NVDA", "100")).andExpect(status().isCreated());

        for (int index = 1; index < 20; index++) {
            createPlan(alice, "계획 " + index, plan("NVDA", "100")).andExpect(status().isCreated());
        }
        createPlan(alice, "스물한 번째", plan("NVDA", "100")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_LIMIT_EXCEEDED"));
    }

    @Test
    @DisplayName("다른 사용자의 포트폴리오는 없는 것과 같고 바꾸거나 지울 수 없다")
    void otherUsersPortfoliosAreInvisible() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        TestDevice bob = signedIn("bob@example.com");
        String actualId = id(createActual(alice, "앨리스 계좌", held("NVDA", "5", "100")).andExpect(status().isCreated()));

        bob.send(get("/api/portfolios/" + actualId)).andExpect(status().isNotFound());
        update(bob, actualId, "해킹", List.of(held("SPY", "1", "1"))).andExpect(status().isNotFound());
        bob.sendWithToken(delete("/api/portfolios/" + actualId)).andExpect(status().isNotFound());
        convert(bob, actualId, null).andExpect(status().isNotFound());
        bob.send(get("/api/portfolios")).andExpect(jsonPath("$.portfolios.length()").value(0));
        bob.send(get("/api/portfolios/performance")).andExpect(status().isOk())
            .andExpect(jsonPath("$.portfolios.length()").value(0)).andExpect(jsonPath("$.consolidated").doesNotExist());

        alice.send(get("/api/portfolios/" + actualId)).andExpect(jsonPath("$.name").value("앨리스 계좌"))
            .andExpect(jsonPath("$.items[0].quantity").value(5));
    }

    @Test
    @DisplayName("투자 계획은 실제 수량과 가격을 입력해 한 번만 실제 투자로 전환한다")
    void convertsAPlanOnce() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String planId = id(createPlan(alice, "성장 계획", plan("NVDA", "60", "SPY", "40")).andExpect(status().isCreated()));

        convert(alice, planId, null, held("NVDA", "2", "100")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("holdings"));
        convert(alice, planId, null, held("NVDA", "2", "100"), held("AAPL", "1", "1"))
            .andExpect(status().isBadRequest());
        convert(alice, planId, null, Map.of("symbol", "NVDA", "quantity", 2), held("SPY", "1", "1"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("holdings[0].averagePrice"));

        String actualId = id(convert(alice, planId, null, held("NVDA", "2", "100"), held("SPY", "1", "400"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.kind").value("ACTUAL"))
            .andExpect(jsonPath("$.name").value("성장 계획 (실제)")));
        alice.send(get("/api/portfolios/" + planId)).andExpect(jsonPath("$.kind").value("PLAN"))
            .andExpect(jsonPath("$.convertedPortfolioId").value(actualId));

        convert(alice, planId, "다른 이름", held("NVDA", "2", "100"), held("SPY", "1", "400"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PORTFOLIO_ALREADY_CONVERTED"));
        convert(alice, actualId, null, held("NVDA", "2", "100")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PORTFOLIO_NOT_A_PLAN"));
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.portfolios where kind = 'ACTUAL'",
            Integer.class)).isEqualTo(1);

        alice.sendWithToken(delete("/api/portfolios/" + actualId)).andExpect(status().isNoContent());
        alice.send(get("/api/portfolios/" + planId)).andExpect(jsonPath("$.convertedPortfolioId").doesNotExist());
        convert(alice, planId, "다시 전환", held("NVDA", "1", "90"), held("SPY", "1", "390"))
            .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("같은 계획을 동시에 전환해도 실제 투자는 하나만 만들어진다")
    void concurrentConversionsCreateOneActual() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        String planId = id(createPlan(alice, "동시 계획", plan("NVDA", "100")).andExpect(status().isCreated()));
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int index = 0; index < 5; index++) {
                String name = "전환 " + index;
                results.add(pool.submit(() -> convert(alice, planId, name, held("NVDA", "1", "1"))
                    .andReturn().getResponse().getStatus()));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).filteredOn(code -> code == 201).hasSize(1);
            assertThat(statuses).filteredOn(code -> code == 409).hasSize(4);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.portfolios where kind = 'ACTUAL'",
            Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("회원 탈퇴는 관심 종목과 모든 포트폴리오를 함께 지우고 다른 사용자의 데이터는 남긴다")
    void withdrawalDeletesPersonalData() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        TestDevice bob = signedIn("bob@example.com");
        addToWatchlist(alice, "NVDA").andExpect(status().isCreated());
        createActual(alice, "계좌", held("NVDA", "1", "1")).andExpect(status().isCreated());
        createPlan(alice, "계획", plan("SPY", "100")).andExpect(status().isCreated());
        addToWatchlist(bob, "SPY").andExpect(status().isCreated());
        createPlan(bob, "밥 계획", plan("SPY", "100")).andExpect(status().isCreated());

        alice.withdraw(aliceId, PASSWORD).andExpect(status().isNoContent());

        for (String table : List.of("watchlist_items", "portfolios")) {
            assertThat(jdbc.queryForObject("select count(*) from quantpilot." + table + " where user_id = ?",
                Integer.class, aliceId)).isZero();
            assertThat(jdbc.queryForObject("select count(*) from quantpilot." + table + " where user_id = ?",
                Integer.class, bobId)).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("select count(*) from quantpilot.portfolio_items", Integer.class)).isEqualTo(1);
    }

    // ----- performance and comparison -----

    @Test
    @DisplayName("성과는 실제 투자만 업종과 함께 Analytics에 보내고 계획은 제외한다")
    void performanceSendsOnlyActualHoldings() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        createPlan(alice, "계획", plan("AAPL", "100")).andExpect(status().isCreated());
        String first = id(createActual(alice, "A 계좌", held("NVDA", "3", "100"), held("BLNK", "1", "5"))
            .andExpect(status().isCreated()));
        createActual(alice, "B 계좌", held("NVDA", "2", "90")).andExpect(status().isCreated());

        alice.send(get("/api/portfolios/performance")).andExpect(status().isOk())
            .andExpect(jsonPath("$.asOf").value("2026-12-11"))
            .andExpect(jsonPath("$.portfolios.length()").value(2))
            .andExpect(jsonPath("$.portfolios[0].id").value(first))
            .andExpect(jsonPath("$.portfolios[0].totals.marketValue").value(400))
            .andExpect(jsonPath("$.consolidated.totals.marketValue").value(600))
            .andExpect(jsonPath("$.consolidated.holdings.length()").value(2));

        JsonNode sent = JSON.readTree(received.get("/holdings-valuation"));
        assertThat(sent.get("portfolios")).hasSize(2);
        assertThat(sent.toString()).doesNotContain("AAPL");
        assertThat(sent.get("sectors").get("NVDA").asText()).isEqualTo("Technology");
        assertThat(sent.get("sectors").has("BLNK")).isFalse();
        assertThat(sent.get("portfolios").get(0).get("holdings").get(0).get("averagePrice").decimalValue())
            .isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("보유 자산이 없으면 Analytics를 부르지 않고 빈 성과를 돌려준다")
    void performanceWithoutHoldingsIsEmpty() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        createPlan(alice, "계획만", plan("AAPL", "100")).andExpect(status().isCreated());

        alice.send(get("/api/portfolios/performance")).andExpect(status().isOk())
            .andExpect(jsonPath("$.portfolios.length()").value(0))
            .andExpect(jsonPath("$.consolidated").doesNotExist());
        assertThat(received).doesNotContainKey("/holdings-valuation");
    }

    @Test
    @DisplayName("계좌 전체 편입 비교는 통합 보유 비중을 기준으로 후보를 더해 비교한다")
    void inclusionComparisonUsesTheConsolidatedWeights() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        createPlan(alice, "계획", plan("AAPL", "100")).andExpect(status().isCreated());
        createActual(alice, "A", held("NVDA", "3", "100")).andExpect(status().isCreated());
        createActual(alice, "B", held("NVDA", "1", "90"), held("SPY", "4", "400")).andExpect(status().isCreated());

        postComparison(alice, comparisonBody("[{\"symbol\":\"BLNK\",\"weightPercent\":10}]"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.holdings.asOf").value("2026-12-11"))
            .andExpect(jsonPath("$.holdings.marketValue").value(800))
            .andExpect(jsonPath("$.holdings.allocations[0].symbol").value("NVDA"))
            .andExpect(jsonPath("$.holdings.allocations[0].weightPercent").value(50))
            .andExpect(jsonPath("$.comparison.scenarios[0].name").value("후보 편입"))
            .andExpect(jsonPath("$.comparison.scenarios[0].type").value("CANDIDATE"));

        JsonNode sent = JSON.readTree(received.get("/portfolio-comparison"));
        assertThat(sent.get("symbols")).extracting(JsonNode::asText).containsExactly("NVDA", "SPY");
        assertThat(sent.get("weights").get("mode").asText()).isEqualTo("MANUAL");
        assertThat(sent.get("scenarios").get(0).get("candidates").get(0).get("symbol").asText()).isEqualTo("BLNK");
        assertThat(sent.toString()).doesNotContain("AAPL");
    }

    @Test
    @DisplayName("보유 자산이 없거나 가격이 없거나 후보가 잘못되면 비교하지 않는다")
    void inclusionComparisonRefusals() throws Exception {
        TestDevice alice = signedIn("alice@example.com");
        postComparison(alice, comparisonBody("[{\"symbol\":\"BLNK\",\"weightPercent\":10}]"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PORTFOLIO_NO_HOLDINGS"));

        createActual(alice, "A", held("NVDA", "3", "100"), held("SPY", "4", "400")).andExpect(status().isCreated());
        postComparison(alice, comparisonBody("[]")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("candidates"));
        postComparison(alice, comparisonBody("[{\"symbol\":\"BLNK\",\"weightPercent\":100}]"))
            .andExpect(status().isBadRequest());
        postComparison(alice, comparisonBody(
            "[{\"symbol\":\"BLNK\",\"weightPercent\":5},{\"symbol\":\"BLNK\",\"weightPercent\":5}]"))
            .andExpect(status().isBadRequest());
        postComparison(alice, comparisonBody("[{\"symbol\":\"NVDA\",\"weightPercent\":5}]"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("candidates[0].symbol"));
        postComparison(alice, comparisonBody("[{\"symbol\":\"ZZZZ\",\"weightPercent\":5}]"))
            .andExpect(status().isBadRequest());
        assertThat(received).doesNotContainKey("/portfolio-comparison");

        comparisonStatus.set(422);
        postComparison(alice, comparisonBody("[{\"symbol\":\"BLNK\",\"weightPercent\":5}]"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].field").value("candidates[0].symbol"));

        comparisonStatus.set(200);
        hideQuotes.set(true);
        postComparison(alice, comparisonBody("[{\"symbol\":\"BLNK\",\"weightPercent\":5}]"))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("ANALYSIS_INSUFFICIENT_DATA"))
            .andExpect(jsonPath("$.errors[0].field").value("holdings"));
    }

    // ----- helpers -----

    private ResultActions addToWatchlist(TestDevice device, String symbol) throws Exception {
        return device.sendWithToken(post("/api/watchlist").contentType(MediaType.APPLICATION_JSON)
            .content("{\"symbol\":\"" + symbol + "\"}"));
    }

    private ResultActions postComparison(TestDevice device, String body) throws Exception {
        return device.sendWithToken(post("/api/portfolios/inclusion-comparison")
            .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String comparisonBody(String candidates) {
        return "{\"period\":{\"startDate\":\"2025-01-01\",\"endDate\":\"2025-12-31\"},\"candidates\":"
            + candidates + "}";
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

    private ResultActions createPlan(TestDevice device, String name, List<Map<String, Object>> items)
        throws Exception {
        return create(device, "PLAN", name, items);
    }

    @SafeVarargs
    private ResultActions createActual(TestDevice device, String name, Map<String, Object>... items)
        throws Exception {
        return create(device, "ACTUAL", name, List.of(items));
    }

    private ResultActions create(TestDevice device, String kind, String name, List<Map<String, Object>> items)
        throws Exception {
        return device.sendWithToken(post("/api/portfolios").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("kind", kind, "name", name, "items", items))));
    }

    private ResultActions update(TestDevice device, String id, String name, List<Map<String, Object>> items)
        throws Exception {
        return device.sendWithToken(put("/api/portfolios/" + id).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsString(Map.of("name", name, "items", items))));
    }

    @SafeVarargs
    private ResultActions convert(TestDevice device, String planId, String name, Map<String, Object>... holdings)
        throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("holdings", List.of(holdings));
        if (name != null) {
            body.put("name", name);
        }
        return device.sendWithToken(post("/api/portfolios/" + planId + "/conversion")
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)));
    }

    private static String id(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
            .get("id").asText();
    }
}
