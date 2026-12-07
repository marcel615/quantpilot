package com.github.marcel615.quantpilot.market.dto.response;

import java.util.List;

import com.github.marcel615.quantpilot.market.Instrument;

public record InstrumentResponse(
    String symbol,
    String name,
    String type,
    String exchange,
    String sector,
    String classification,
    String tradingViewSymbol
) {
    public static InstrumentResponse from(Instrument instrument) {
        return new InstrumentResponse(instrument.symbol(), instrument.name(), instrument.type(), instrument.exchange(),
            instrument.sector(), instrument.classification(), instrument.tradingViewSymbol());
    }

    public static List<InstrumentResponse> fromAll(List<Instrument> instruments) {
        return instruments.stream().map(InstrumentResponse::from).toList();
    }
}
