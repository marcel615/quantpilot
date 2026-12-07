package com.github.marcel615.quantpilot.analysis.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.client.RiskAnalysisRequest;
import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioRiskResponse;
import com.github.marcel615.quantpilot.analysis.exception.InvalidConditionsException;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.market.Instrument;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PortfolioRiskService {
    private final SupportedSymbols supported;
    private final MarketCatalog catalog;
    private final AnalyticsClient analytics;

    public PortfolioRiskResponse analyze(ConditionsRequest request) {
        List<FieldError> unsupported = supported.unsupported(request.symbols());
        if (!unsupported.isEmpty()) {
            throw new InvalidConditionsException(unsupported);
        }
        PortfolioRiskResponse result = analytics.analyzeRisk(RiskAnalysisRequest.of(request, sectors(request.symbols())));
        if (result == null || !result.isComplete(request.symbols())) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT);
        }
        return result;
    }

    /** The catalog's sector (or ETF category group) of every requested symbol that has one. */
    private Map<String, String> sectors(List<String> symbols) {
        Map<String, String> sectors = new HashMap<>();
        if (symbols == null) {
            return sectors;
        }
        Map<String, Instrument> instruments = catalog.instruments();
        symbols.stream().filter(Objects::nonNull).distinct().forEach(symbol -> {
            Instrument instrument = instruments.get(symbol);
            if (instrument != null && instrument.sector() != null && !instrument.sector().isBlank()) {
                sectors.put(symbol, instrument.sector());
            }
        });
        return sectors;
    }
}
