package com.github.marcel615.quantpilot.market.service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import com.github.marcel615.quantpilot.market.Instrument;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MarketService {
    private static final int PAGE_SIZE = 24;
    private final MarketCatalog catalog;

    public Search search(String q, String type, String classification, int offset) {
        String query = q.strip().toUpperCase(Locale.ROOT);
        List<Instrument> candidates = catalog.instruments().values().stream()
            .filter(row -> type.isEmpty() || type.equals(row.type()))
            .toList();
        List<String> classifications = candidates.stream().map(Instrument::classification)
            .filter(value -> !value.isBlank()).distinct().sorted().toList();
        List<Instrument> matches = candidates.stream()
            .filter(row -> classification.isEmpty() || classification.equals(row.classification()))
            .filter(row -> row.symbol().contains(query) || row.name().toUpperCase(Locale.ROOT).contains(query))
            .sorted(Comparator.comparingInt((Instrument row) -> relevance(row, query)).thenComparing(Instrument::symbol))
            .toList();
        int from = Math.min(offset, matches.size());
        int to = Math.min(from + PAGE_SIZE, matches.size());
        return new Search(matches.subList(from, to), classifications, matches.size(), to < matches.size() ? to : null);
    }

    public Instrument find(String symbol) {
        return catalog.instruments().get(symbol);
    }

    public List<Instrument> selection(List<String> symbols) {
        Map<String, Instrument> instruments = catalog.instruments();
        return symbols.stream().distinct().map(instruments::get).filter(Objects::nonNull).toList();
    }

    public record Search(
        List<Instrument> instruments,
        List<String> classifications,
        int total,
        Integer nextOffset
    ) {}

    private static int relevance(Instrument row, String query) {
        if (row.symbol().equals(query)) {
            return 0;
        }
        return row.symbol().startsWith(query) ? 1 : 2;
    }
}
