package com.github.marcel615.quantpilot.market.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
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
@DisplayName("종목 공급원 장애 응답")
class MarketCatalogUnavailableTest {
    private static HttpServer provider;

    @Autowired
    private MockMvc mvc;

    @DynamicPropertySource
    static void configureFailingCatalog(DynamicPropertyRegistry registry) throws IOException {
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(500, -1);
            }
        });
        provider.start();
        registry.add("quantpilot.market-catalog-url", () -> "http://127.0.0.1:" + provider.getAddress().getPort());
    }

    @AfterAll
    static void stopProvider() {
        if (provider != null) {
            provider.stop(0);
        }
    }

    @Test
    @DisplayName("공급원이 실패하면 모든 종목 조회가 JSON 오류 계약과 함께 503을 반환한다")
    void returnsServiceUnavailableWithTheCommonErrorResponse() throws Exception {
        String[] paths = {
            "/api/market/instruments",
            "/api/market/instruments/NVDA",
            "/api/market/instruments/selection?symbols=NVDA"
        };
        for (String path : paths) {
            mvc.perform(get(path))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("MARKET_CATALOG_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("종목 목록을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요."))
                .andExpect(jsonPath("$.errors").isEmpty());
        }
    }
}
