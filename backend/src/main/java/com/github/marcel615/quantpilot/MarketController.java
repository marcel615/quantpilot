package com.github.marcel615.quantpilot;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.github.marcel615.quantpilot.MarketCatalog.Instrument;

@RestController
@RequestMapping("/api/market/instruments")
class MarketController {
    private static final int PAGE_SIZE = 24;
    private final MarketCatalog catalog;

    MarketController(MarketCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    SearchResult search(@RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = "") String type,
                        @RequestParam(defaultValue = "") String classification,
                        @RequestParam(defaultValue = "0") int offset) {
        if (q.length() > 80 || classification.length() > 120 || offset < 0
            || !List.of("", "STOCK", "ETF").contains(type)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid instrument search");
        }
        String query = q.strip().toUpperCase(Locale.ROOT);
        var candidates = catalog.instruments().values().stream()
            .filter(row -> type.isEmpty() || type.equals(row.type()))
            .toList();
        var classifications = candidates.stream().map(Instrument::classification)
            .filter(value -> !value.isBlank()).distinct().sorted().toList();
        var matches = candidates.stream()
            .filter(row -> classification.isEmpty() || classification.equals(row.classification()))
            .filter(row -> row.symbol().contains(query) || row.name().toUpperCase(Locale.ROOT).contains(query))
            .sorted(Comparator.comparingInt((Instrument row) -> relevance(row, query)).thenComparing(Instrument::symbol))
            .toList();
        int from = Math.min(offset, matches.size());
        int to = Math.min(from + PAGE_SIZE, matches.size());
        return new SearchResult(matches.subList(from, to), classifications, matches.size(), to < matches.size() ? to : null);
    }

    @GetMapping("/{symbol}")
    Instrument detail(@PathVariable String symbol) {
        var instrument = catalog.instruments().get(symbol);
        if (instrument == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Instrument not found");
        }
        return instrument;
    }

    @GetMapping("/selection")
    List<Instrument> selection(@RequestParam List<String> symbols) {
        if (symbols.size() > 40) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Too many instruments");
        }
        var instruments = catalog.instruments();
        return symbols.stream().distinct().map(instruments::get).filter(Objects::nonNull).toList();
    }

    private static int relevance(Instrument row, String query) {
        if (row.symbol().equals(query)) {
            return 0;
        }
        return row.symbol().startsWith(query) ? 1 : 2;
    }

    @ExceptionHandler(MarketCatalog.Unavailable.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    void unavailable() {}

    record SearchResult(List<Instrument> instruments, List<String> classifications, int total, Integer nextOffset) {}
}
