package com.github.marcel615.quantpilot.market.dto.response;

import java.util.List;

public record InstrumentSearchResponse(
    List<InstrumentResponse> instruments, List<String> classifications, int total, Integer nextOffset
) {}
