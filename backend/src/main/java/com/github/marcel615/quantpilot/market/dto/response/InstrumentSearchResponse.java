package com.github.marcel615.quantpilot.market.dto.response;

import java.util.List;

import com.github.marcel615.quantpilot.market.dto.InstrumentSearchResult;

public record InstrumentSearchResponse(
    List<InstrumentResponse> instruments,
    List<String> classifications,
    int total,
    Integer nextOffset
) {
    public static InstrumentSearchResponse from(InstrumentSearchResult search) {
        return new InstrumentSearchResponse(InstrumentResponse.fromAll(search.instruments()),
            search.classifications(), search.total(), search.nextOffset());
    }
}
