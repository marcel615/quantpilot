package com.github.marcel615.quantpilot.portfolio.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
import com.github.marcel615.quantpilot.portfolio.dto.request.PortfolioItemRequest;
import com.github.marcel615.quantpilot.portfolio.entity.ChangeReason;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioKind;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Checks the names and items of a portfolio and reports every violation under its field, so one answer shows the
 * user everything to fix.
 */
@Component
@RequiredArgsConstructor
class PortfolioInputValidator {
    static final int MAX_NAME_LENGTH = 40;
    static final int MAX_ITEMS = 40;
    static final int MAX_MEMO_LENGTH = 100;
    static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    // Bounds of the numeric columns and of the analysis service, whichever is stricter.
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("999999999999");
    // Browsers hold a number exactly up to about fifteen significant digits, so more would be saved as another value.
    private static final int MAX_DIGITS = 15;
    private static final BigDecimal MAX_PRICE = new BigDecimal("1000000000");
    private static final Pattern SYMBOL = Pattern.compile("[A-Z0-9]{1,12}([.-][A-Z0-9]{1,4})?");

    private final MarketCatalog catalog;

    /** The name without surrounding blanks. */
    String name(String name, List<FieldError> errors) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty() || trimmed.codePointCount(0, trimmed.length()) > MAX_NAME_LENGTH) {
            errors.add(new FieldError("name", "이름은 1자 이상 " + MAX_NAME_LENGTH + "자 이하로 입력해 주세요."));
        }
        return trimmed;
    }

    /** The validated items of {@code kind}, or an empty list when {@code errors} got new entries. */
    List<PortfolioItem> items(PortfolioKind kind, String field, List<PortfolioItemRequest> requested,
        List<FieldError> errors) {
        if (requested == null || requested.isEmpty() || requested.size() > MAX_ITEMS) {
            errors.add(new FieldError(field, "종목은 1개 이상 " + MAX_ITEMS + "개 이하로 입력해 주세요."));
            return List.of();
        }
        int before = errors.size();
        Set<String> supported = catalog.supportedSymbols();
        Set<String> seen = new HashSet<>();
        List<PortfolioItem> items = new ArrayList<>();
        BigDecimal weights = BigDecimal.ZERO;
        for (int index = 0; index < requested.size(); index++) {
            PortfolioItemRequest item = requested.get(index);
            String prefix = field + "[" + index + "].";
            if (item == null) {
                errors.add(new FieldError(field + "[" + index + "]", "종목 정보를 입력해 주세요."));
                continue;
            }
            symbol(item.symbol(), prefix, supported, seen, errors);
            if (kind == PortfolioKind.PLAN) {
                BigDecimal weight = bounded(item.targetWeightPercent(), HUNDRED, 2, prefix + "targetWeightPercent",
                    "목표 비중은 0 초과 100 이하이고 소수 둘째 자리까지의 숫자여야 합니다.", errors);
                unused(item.quantity(), prefix + "quantity", "투자 계획에는 보유 수량이 없습니다.", errors);
                unused(item.averagePrice(), prefix + "averagePrice", "투자 계획에는 매입 가격이 없습니다.", errors);
                if (weight != null) {
                    weights = weights.add(weight);
                }
                if (errors.size() == before && weight != null) {
                    items.add(PortfolioItem.planned(item.symbol(), weight));
                }
            } else {
                BigDecimal quantity = bounded(item.quantity(), MAX_QUANTITY, 8, prefix + "quantity",
                    "보유 수량은 0 초과, 유효숫자 15자리 이하이고 소수 여덟째 자리까지의 숫자여야 합니다.", errors);
                BigDecimal price = bounded(item.averagePrice(), MAX_PRICE, 4, prefix + "averagePrice",
                    "평균 매입 가격은 0 초과, 유효숫자 15자리 이하이고 소수 넷째 자리까지의 숫자여야 합니다.", errors);
                unused(item.targetWeightPercent(), prefix + "targetWeightPercent",
                    "실제 투자에는 목표 비중이 없습니다.", errors);
                if (errors.size() == before && quantity != null && price != null) {
                    items.add(PortfolioItem.held(item.symbol(), quantity, price));
                }
            }
        }
        if (kind == PortfolioKind.PLAN && errors.size() == before && weights.compareTo(HUNDRED) != 0) {
            errors.add(new FieldError(field, "목표 비중의 합계는 정확히 100%여야 합니다. 현재 "
                + weights.stripTrailingZeros().toPlainString() + "%입니다."));
        }
        return errors.size() == before ? items : List.of();
    }

    /** The reason of an update: EDITED unless a holding says that it was a trade, a rebalancing or a correction. */
    ChangeReason reason(PortfolioKind kind, String value, List<FieldError> errors) {
        if (value == null || value.isBlank() || "EDITED".equals(value)) {
            return ChangeReason.EDITED;
        }
        boolean allowed = kind == PortfolioKind.ACTUAL
            && List.of("TRADE", "REBALANCING", "CORRECTION").contains(value);
        if (!allowed) {
            errors.add(new FieldError("reason", kind == PortfolioKind.ACTUAL
                ? "변경 사유는 TRADE, REBALANCING, CORRECTION 중 하나여야 합니다."
                : "투자 계획의 변경 사유는 지정할 수 없습니다."));
            return ChangeReason.EDITED;
        }
        return ChangeReason.valueOf(value);
    }

    /** The memo without surrounding blanks, or null when there is none. */
    String memo(String value, List<FieldError> errors) {
        String trimmed = value == null ? "" : value.strip();
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_MEMO_LENGTH) {
            errors.add(new FieldError("memo", "메모는 " + MAX_MEMO_LENGTH + "자 이하로 입력해 주세요."));
            return null;
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private void symbol(String symbol, String prefix, Set<String> supported, Set<String> seen,
        List<FieldError> errors) {
        if (symbol == null || !SYMBOL.matcher(symbol).matches()) {
            errors.add(new FieldError(prefix + "symbol", "종목은 대문자 티커 형식이어야 합니다."));
        } else if (!supported.contains(symbol)) {
            errors.add(new FieldError(prefix + "symbol", "지원하지 않는 종목입니다: " + symbol));
        } else if (!seen.add(symbol)) {
            errors.add(new FieldError(prefix + "symbol", "같은 종목을 두 번 넣을 수 없습니다: " + symbol));
        }
    }

    private static BigDecimal bounded(BigDecimal value, BigDecimal maximum, int scale, String field, String message,
        List<FieldError> errors) {
        if (value == null || value.signum() <= 0 || value.compareTo(maximum) > 0
            || value.stripTrailingZeros().scale() > scale || value.stripTrailingZeros().precision() > MAX_DIGITS) {
            errors.add(new FieldError(field, message));
            return null;
        }
        return value;
    }

    private static void unused(BigDecimal value, String field, String message, List<FieldError> errors) {
        if (value != null) {
            errors.add(new FieldError(field, message));
        }
    }

    static BusinessException invalid(List<FieldError> errors) {
        return new BusinessException(ErrorCode.INVALID_REQUEST, errors);
    }
}
