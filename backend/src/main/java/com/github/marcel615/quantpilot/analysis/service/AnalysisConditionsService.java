package com.github.marcel615.quantpilot.analysis.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient.ConditionsOutcome;
import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.ConditionErrors.FieldError;
import com.github.marcel615.quantpilot.analysis.dto.response.ConfirmedConditions;
import com.github.marcel615.quantpilot.market.dto.response.InstrumentResponse;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AnalysisConditionsService {
    private final MarketCatalog catalog;
    private final AnalyticsClient analytics;

    public AnalysisConditionsService(MarketCatalog catalog, AnalyticsClient analytics) {
        this.catalog = catalog;
        this.analytics = analytics;
    }

    public ConfirmedConditions confirm(ConditionsRequest request) {
        List<FieldError> errors = new ArrayList<>(unsupportedSymbols(request.symbols()));
        ConditionsOutcome outcome = analytics.confirm(request);
        if (outcome.rejection() != null) {
            errors.addAll(outcome.rejection().errors());
        }
        if (!errors.isEmpty()) {
            throw new InvalidConditions(errors);
        }
        ConfirmedConditions confirmed = outcome.confirmed();
        if (confirmed == null || !confirmed.isComplete(request.symbols())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Incomplete analysis conditions");
        }
        return confirmed;
    }

    private List<FieldError> unsupportedSymbols(List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            return List.of();
        }
        Map<String, InstrumentResponse> supported = catalog.instruments();
        // Echo only a few, shortened names so a huge request cannot be reflected back.
        List<String> unsupported = symbols.stream().filter(Objects::nonNull).distinct()
            .filter(symbol -> !supported.containsKey(symbol)).limit(5)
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

    public static final class InvalidConditions extends RuntimeException {
        private final List<FieldError> errors;

        private InvalidConditions(List<FieldError> errors) {
            this.errors = errors;
        }

        public List<FieldError> errors() {
            return errors;
        }
    }
}
