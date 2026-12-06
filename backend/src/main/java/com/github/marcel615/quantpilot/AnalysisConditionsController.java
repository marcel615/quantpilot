package com.github.marcel615.quantpilot;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Confirms the analysis conditions a user entered. This service checks the selected symbols against the supported
 * catalog; the analytics service owns the period, risk-target and weight rules so they exist in one place.
 */
@RestController
@RequestMapping("/api/analysis/conditions")
class AnalysisConditionsController {
    private final MarketCatalog catalog;
    private final RestClient analytics;
    private final ObjectMapper json;

    AnalysisConditionsController(MarketCatalog catalog, AnalyticsClient client, ObjectMapper json) {
        this.catalog = catalog;
        this.analytics = client.rest();
        this.json = json;
    }

    @PostMapping
    ResponseEntity<?> confirm(@RequestBody ConditionsRequest request) {
        var errors = new ArrayList<FieldError>();
        errors.addAll(unsupportedSymbols(request.symbols()));

        var outcome = askAnalytics(request);
        if (outcome.rejection() != null) {
            errors.addAll(outcome.rejection().errors());
        }
        if (!errors.isEmpty()) {
            return ResponseEntity.badRequest().body(new Rejection(errors));
        }
        var confirmed = outcome.confirmed();
        if (confirmed == null || !confirmed.isComplete(request.symbols())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Incomplete analysis conditions");
        }
        return ResponseEntity.ok(confirmed);
    }

    private List<FieldError> unsupportedSymbols(List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            return List.of();
        }
        var supported = catalog.instruments();
        // Echo only a few, shortened names so a huge request cannot be reflected back.
        var unsupported = symbols.stream().filter(Objects::nonNull).distinct()
            .filter(symbol -> !supported.containsKey(symbol)).limit(5)
            .map(AnalysisConditionsController::shorten).toList();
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

    private Outcome askAnalytics(ConditionsRequest request) {
        try {
            // Send a sized body: the Python server does not read chunked requests.
            byte[] body = json.writeValueAsBytes(request);
            return analytics.post().uri("/portfolio-conditions").contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((clientRequest, response) -> {
                    if (response.getStatusCode().value() == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
                        var rejection = response.bodyTo(Rejection.class);
                        if (rejection == null || rejection.errors() == null || rejection.errors().isEmpty()) {
                            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unreadable rejection");
                        }
                        return new Outcome(null, rejection);
                    }
                    if (response.getStatusCode().is2xxSuccessful()) {
                        return new Outcome(response.bodyTo(Confirmed.class), null);
                    }
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Analysis unavailable");
                });
        } catch (RestClientException | JsonProcessingException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Analysis unavailable", exception);
        }
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Rejection> unreadable() {
        return ResponseEntity.badRequest()
            .body(new Rejection(List.of(new FieldError("body", "요청 본문의 형식이 올바르지 않습니다."))));
    }

    @ExceptionHandler(MarketCatalog.Unavailable.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    void catalogUnavailable() {}

    record ConditionsRequest(List<String> symbols, Period period, String riskTarget, Weights weights) {}
    record Period(String startDate, String endDate) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Weights(String mode, BigDecimal minimumWeightPercent, List<Allocation> allocations) {}
    record Allocation(String symbol, BigDecimal weightPercent) {}

    record Confirmed(List<String> symbols, Period period, String riskTarget, Weights weights) {
        boolean isComplete(List<String> requested) {
            return symbols != null && symbols.equals(requested) && period != null && riskTarget != null
                && weights != null && weights.mode() != null && weights.allocations() != null
                && weights.allocations().size() == symbols.size()
                && weights.allocations().stream().allMatch(item -> item != null && item.weightPercent() != null);
        }
    }

    record FieldError(String field, String message) {}
    record Rejection(List<FieldError> errors) {}
    private record Outcome(Confirmed confirmed, Rejection rejection) {}
}
