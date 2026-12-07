package com.github.marcel615.quantpilot.market.service;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletionException;

import com.github.marcel615.quantpilot.market.client.FinanceDatabaseClient;
import com.github.marcel615.quantpilot.market.dto.response.InstrumentResponse;
import com.fasterxml.jackson.databind.RuntimeJsonMappingException;
import org.springframework.stereotype.Service;

@Service
public class MarketCatalog {
    private final FinanceDatabaseClient provider;
    private volatile Map<String, InstrumentResponse> instruments;
    private long retryAfter;

    public MarketCatalog(FinanceDatabaseClient provider) {
        this.provider = provider;
    }

    public Map<String, InstrumentResponse> instruments() {
        Map<String, InstrumentResponse> current = instruments;
        return current == null ? load() : current;
    }

    private synchronized Map<String, InstrumentResponse> load() {
        if (instruments != null) {
            return instruments;
        }
        if (retryAfter != 0 && retryAfter - System.nanoTime() > 0) {
            throw new Unavailable();
        }
        try {
            instruments = provider.download();
            return instruments;
        } catch (IOException | RuntimeJsonMappingException | CompletionException error) {
            retryAfter = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            throw new Unavailable(error);
        }
    }

    public static final class Unavailable extends RuntimeException {
        private Unavailable() {}

        private Unavailable(Throwable cause) {
            super(cause);
        }
    }
}
