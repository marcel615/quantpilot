package com.github.marcel615.quantpilot.analysis.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient.ConditionsOutcome;
import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.ConfirmedConditions;
import com.github.marcel615.quantpilot.analysis.exception.InvalidConditionsException;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.ErrorResponse.FieldError;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AnalysisConditionsService {
    private final MarketCatalog catalog;
    private final AnalyticsClient analytics;

    public ConfirmedConditions confirm(ConditionsRequest request) {
        List<FieldError> errors = new ArrayList<>(unsupportedSymbols(request.symbols()));
        ConditionsOutcome outcome = analytics.confirm(request);
        if (outcome.rejection() != null) {
            errors.addAll(outcome.rejection().errors());
        }
        if (!errors.isEmpty()) {
            throw new InvalidConditionsException(errors);
        }
        ConfirmedConditions confirmed = outcome.confirmed();
        if (confirmed == null || !confirmed.isComplete(request.symbols())) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_CONDITIONS);
        }
        return confirmed;
    }

    private List<FieldError> unsupportedSymbols(List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            return List.of();
        }
        Set<String> supported = catalog.supportedSymbols();
        // Echo only a few, shortened names so a huge request cannot be reflected back.
        List<String> unsupported = symbols.stream().filter(Objects::nonNull).distinct()
            .filter(symbol -> !supported.contains(symbol)).limit(5)
            .map(AnalysisConditionsService::shorten).toList();
        if (unsupported.isEmpty()) {
            return List.of();
        }
        return List.of(new FieldError("symbols", "지원하지 않는 종목입니다: " + String.join(", ", unsupported)));
    }

    private static String shorten(String symbol) {
        // Cut on code points so a surrogate pair is never split.
        return symbol.codePointCount(0, symbol.length()) <= 20 ? symbol
            : symbol.substring(0, symbol.offsetByCodePoints(0, 20)) + "…";
    }
}
