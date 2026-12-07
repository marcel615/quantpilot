package com.github.marcel615.quantpilot.market.controller;

import java.util.List;

import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.market.Instrument;
import com.github.marcel615.quantpilot.market.dto.response.InstrumentResponse;
import com.github.marcel615.quantpilot.market.dto.response.InstrumentSearchResponse;
import com.github.marcel615.quantpilot.market.service.MarketService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/market/instruments")
public class MarketController {
    private final MarketService market;

    @GetMapping
    public ResponseEntity<InstrumentSearchResponse> search(
        @RequestParam(defaultValue = "") String q,
        @RequestParam(defaultValue = "") String type,
        @RequestParam(defaultValue = "") String classification,
        @RequestParam(defaultValue = "0") int offset
    ) {
        if (q.length() > 80 || classification.length() > 120 || offset < 0
            || !List.of("", "STOCK", "ETF").contains(type)) {
            throw new BusinessException(ErrorCode.INVALID_INSTRUMENT_SEARCH);
        }
        return ResponseEntity.ok(InstrumentSearchResponse.from(market.search(q, type, classification, offset)));
    }

    @GetMapping("/{symbol}")
    public ResponseEntity<InstrumentResponse> detail(@PathVariable String symbol) {
        Instrument instrument = market.find(symbol);
        if (instrument == null) {
            throw new BusinessException(ErrorCode.INSTRUMENT_NOT_FOUND);
        }
        return ResponseEntity.ok(InstrumentResponse.from(instrument));
    }

    @GetMapping("/selection")
    public ResponseEntity<List<InstrumentResponse>> selection(@RequestParam List<String> symbols) {
        if (symbols.size() > 40) {
            throw new BusinessException(ErrorCode.TOO_MANY_INSTRUMENTS);
        }
        return ResponseEntity.ok(InstrumentResponse.fromAll(market.selection(symbols)));
    }
}
