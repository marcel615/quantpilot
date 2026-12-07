package com.github.marcel615.quantpilot.market.controller;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import com.github.marcel615.quantpilot.market.client.FinanceDatabaseClient;
import com.github.marcel615.quantpilot.market.exception.MarketCatalogUnavailableException;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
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
class MarketControllerTest {
    private static final String STOCK_HEADER = "symbol,name,currency,sector,industry,exchange,delisted\n";
    private static final String FUND_HEADER = "symbol,name,currency,category_group,category,exchange,delisted\n";
    private static HttpServer provider;

    @Autowired
    private MockMvc mvc;

    @DynamicPropertySource
    static void configureCatalog(DynamicPropertyRegistry registry) throws IOException {
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/database/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                String csv = switch (path) {
                    case "/database/equities/NMS.csv" -> STOCK_HEADER + """
                            NVDA,NVIDIA Corporation,USD,Technology,Semiconductors,NMS,false
                            OLDX,Old listing,USD,Technology,Semiconductors,NMS,true
                            """;
                    case "/database/equities/NYQ.csv" -> STOCK_HEADER + """
                            BRK-B,"Berkshire Hathaway, Inc.",USD,Financials,Insurance,NYQ,
                            """;
                    case "/database/etfs/PCX.csv" -> FUND_HEADER + """
                            SPY,SPDR S&P 500 ETF Trust,USD,Equity,Large Cap,PCX,false
                            """;
                    default -> path.contains("/etfs/") ? FUND_HEADER : STOCK_HEADER;
                };
                byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        provider.createContext("/bad-header/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                String csv = switch (path) {
                    case "/bad-header/equities/NYQ.csv" -> "bad,header\n";
                    case "/bad-header/equities/NMS.csv" ->
                        STOCK_HEADER + "NVDA,NVIDIA Corporation,USD,Technology,Semiconductors,NMS,false\n";
                    default -> path.contains("/etfs/") ? FUND_HEADER : STOCK_HEADER;
                };
                byte[] bytes = csv.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        provider.start();
        registry.add("quantpilot.market-catalog-url", () -> providerUrl() + "/database");
    }

    @AfterAll
    static void stopCatalog() {
        if (provider != null) {
            provider.stop(0);
        }
    }

    @Test
    void searchesNameAndIndustryAndExcludesDelistedInstruments() throws Exception {
        mvc.perform(get("/api/market/instruments").param("q", "nvidia")
                .param("classification", "Semiconductors").param("type", "STOCK"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.instruments[0].symbol").value("NVDA"))
            .andExpect(jsonPath("$.instruments[0].tradingViewSymbol").value("NASDAQ:NVDA"));
        mvc.perform(get("/api/market/instruments").param("q", "OLDX"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.instruments").isEmpty());
    }

    @Test
    void resolvesEtfAndShareClassAndPreservesSelectionOrder() throws Exception {
        mvc.perform(get("/api/market/instruments/SPY"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.type").value("ETF"))
            .andExpect(jsonPath("$.tradingViewSymbol").value("AMEX:SPY"));
        mvc.perform(get("/api/market/instruments/BRK-B"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tradingViewSymbol").value("NYSE:BRK.B"));
        mvc.perform(get("/api/market/instruments/selection").param("symbols", "SPY,NOPE,NVDA,SPY"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].symbol").value("SPY"))
            .andExpect(jsonPath("$[1].symbol").value("NVDA"))
            .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/market/instruments/NOPE"))
            .andExpect(status().isNotFound())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("MARKET_INSTRUMENT_NOT_FOUND"))
            .andExpect(jsonPath("$.message").value("지원하지 않는 종목입니다."))
            .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void rejectsInvalidSearchAndOversizedSelectionWithTheCommonErrorResponse() throws Exception {
        mvc.perform(get("/api/market/instruments").param("offset", "-1"))
            .andExpect(status().isBadRequest())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("MARKET_INVALID_SEARCH"))
            .andExpect(jsonPath("$.errors").isEmpty());
        String symbols = ("NVDA,").repeat(40) + "SPY";
        mvc.perform(get("/api/market/instruments/selection").param("symbols", symbols))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("MARKET_TOO_MANY_INSTRUMENTS"));
    }

    @Test
    void reportsFrameworkInputFailuresWithTheFieldThatCausedThem() throws Exception {
        mvc.perform(get("/api/market/instruments").param("offset", "many"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
            .andExpect(jsonPath("$.errors[0].field").value("offset"));
        mvc.perform(get("/api/market/instruments/selection"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
            .andExpect(jsonPath("$.errors[0].field").value("symbols"));
    }

    @Test
    void answersABrowserNavigationWithTheJsonErrorContract() throws Exception {
        mvc.perform(get("/api/market/instruments/NOPE").accept(MediaType.TEXT_HTML))
            .andExpect(status().isNotFound())
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("MARKET_INSTRUMENT_NOT_FOUND"));
    }

    @Test
    void handlesProviderFailureAsUnavailable() {
        MarketCatalog failedCatalog = new MarketCatalog(new FinanceDatabaseClient(providerUrl() + "/missing"));
        assertThatThrownBy(failedCatalog::instruments).isInstanceOf(MarketCatalogUnavailableException.class);
    }

    @Test
    void rejectsPartialCatalogWhenOneSourceReturnsTheWrongCsvSchema() {
        MarketCatalog failedCatalog = new MarketCatalog(new FinanceDatabaseClient(providerUrl() + "/bad-header"));
        assertThatThrownBy(failedCatalog::instruments).isInstanceOf(MarketCatalogUnavailableException.class);
    }

    private static String providerUrl() {
        return "http://127.0.0.1:" + provider.getAddress().getPort();
    }
}
