package com.github.marcel615.quantpilot.market.dto;

import java.util.List;

import com.github.marcel615.quantpilot.market.Instrument;

public record InstrumentSearchResult(
    List<Instrument> instruments,
    List<String> classifications,
    int total,
    Integer nextOffset
) {}
