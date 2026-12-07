package com.github.marcel615.quantpilot.market.service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import com.github.marcel615.quantpilot.market.dto.response.InstrumentResponse;
import com.github.marcel615.quantpilot.market.dto.response.InstrumentSearchResponse;
import org.springframework.stereotype.Service;

@Service
public class MarketService {
    private static final int PAGE_SIZE = 24;
    private final MarketCatalog catalog;

    public MarketService(MarketCatalog catalog) {
        this.catalog = catalog;
    }

    public InstrumentSearchResponse search(String q, String type, String classification, int offset) {
        String query = q.strip().toUpperCase(Locale.ROOT);
        List<InstrumentResponse> candidates = catalog.instruments().values().stream()
            .filter(row -> type.isEmpty() || type.equals(row.type()))
            .toList();
        List<String> classifications = candidates.stream().map(InstrumentResponse::classification)
            .filter(value -> !value.isBlank()).distinct().sorted().toList();
        List<InstrumentResponse> matches = candidates.stream()
            .filter(row -> classification.isEmpty() || classification.equals(row.classification()))
            .filter(row -> row.symbol().contains(query) || row.name().toUpperCase(Locale.ROOT).contains(query))
            .sorted(Comparator.comparingInt((InstrumentResponse row) -> relevance(row, query)).thenComparing(InstrumentResponse::symbol))
            .toList();
        int from = Math.min(offset, matches.size());
        int to = Math.min(from + PAGE_SIZE, matches.size());
        return new InstrumentSearchResponse(matches.subList(from, to), classifications, matches.size(), to < matches.size() ? to : null);
    }

    public InstrumentResponse find(String symbol) {
        return catalog.instruments().get(symbol);
    }

    public List<InstrumentResponse> selection(List<String> symbols) {
        Map<String, InstrumentResponse> instruments = catalog.instruments();
        return symbols.stream().distinct().map(instruments::get).filter(Objects::nonNull).toList();
    }

    private static int relevance(InstrumentResponse row, String query) {
        if (row.symbol().equals(query)) {
            return 0;
        }
        return row.symbol().startsWith(query) ? 1 : 2;
    }
}
