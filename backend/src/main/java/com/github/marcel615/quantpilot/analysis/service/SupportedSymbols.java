package com.github.marcel615.quantpilot.analysis.service;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Checks requested analysis symbols against the market catalog. */
@Component
@RequiredArgsConstructor
class SupportedSymbols {
    private final MarketCatalog catalog;

    List<FieldError> unsupported(List<String> symbols) {
        return unsupported("symbols", symbols);
    }

    /** The unsupported symbols of the request field `field`, as one error naming a few of them. */
    List<FieldError> unsupported(String field, List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            return List.of();
        }
        Set<String> supported = catalog.supportedSymbols();
        // Echo only a few, shortened names so a huge request cannot be reflected back.
        List<String> unsupported = symbols.stream().filter(Objects::nonNull).distinct()
            .filter(symbol -> !supported.contains(symbol)).limit(5)
            .map(SupportedSymbols::shorten).toList();
        if (unsupported.isEmpty()) {
            return List.of();
        }
        return List.of(new FieldError(field, "지원하지 않는 종목입니다: " + String.join(", ", unsupported)));
    }

    private static String shorten(String symbol) {
        // Cut on code points so a surrogate pair is never split.
        return symbol.codePointCount(0, symbol.length()) <= 20 ? symbol
            : symbol.substring(0, symbol.offsetByCodePoints(0, 20)) + "…";
    }
}
