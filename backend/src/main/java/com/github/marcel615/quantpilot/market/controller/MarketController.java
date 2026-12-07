package com.github.marcel615.quantpilot.market.controller;

import java.util.List;

import com.github.marcel615.quantpilot.market.Instrument;
import com.github.marcel615.quantpilot.market.dto.response.InstrumentResponse;
import com.github.marcel615.quantpilot.market.dto.response.InstrumentSearchResponse;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
import com.github.marcel615.quantpilot.market.service.MarketService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/market/instruments")
class MarketController {
    private final MarketService market;

    MarketController(MarketService market) {
        this.market = market;
    }

    @GetMapping
    InstrumentSearchResponse search(@RequestParam(defaultValue = "") String q,
                        @RequestParam(defaultValue = "") String type,
                        @RequestParam(defaultValue = "") String classification,
                        @RequestParam(defaultValue = "0") int offset) {
        if (q.length() > 80 || classification.length() > 120 || offset < 0
            || !List.of("", "STOCK", "ETF").contains(type)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid instrument search");
        }
        return InstrumentSearchResponse.from(market.search(q, type, classification, offset));
    }

    @GetMapping("/{symbol}")
    InstrumentResponse detail(@PathVariable String symbol) {
        Instrument instrument = market.find(symbol);
        if (instrument == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Instrument not found");
        }
        return InstrumentResponse.from(instrument);
    }

    @GetMapping("/selection")
    List<InstrumentResponse> selection(@RequestParam List<String> symbols) {
        if (symbols.size() > 40) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Too many instruments");
        }
        return InstrumentResponse.fromAll(market.selection(symbols));
    }

    @ExceptionHandler(MarketCatalog.Unavailable.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    void unavailable() {}
}
