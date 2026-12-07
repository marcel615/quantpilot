package com.github.marcel615.quantpilot.market.dto.response;

public record InstrumentResponse(
    String symbol, String name, String type, String exchange, String sector,
    String classification, String tradingViewSymbol
) {}
