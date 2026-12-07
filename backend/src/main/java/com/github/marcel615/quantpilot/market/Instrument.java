package com.github.marcel615.quantpilot.market;

public record Instrument(
    String symbol,
    String name,
    String type,
    String exchange,
    String sector,
    String classification,
    String tradingViewSymbol
) {}
