package com.github.marcel615.quantpilot.portfolio.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.dto.request.HoldingsValuationRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.HoldingsPerformanceResponse;
import com.github.marcel615.quantpilot.auth.service.AccountGuard;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.market.Instrument;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
import com.github.marcel615.quantpilot.portfolio.entity.Portfolio;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Valuation of the actual holdings of the user of the session. Plans are never part of it. */
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class PortfolioPerformanceService {
    private final PortfolioService portfolios;
    private final AnalyticsClient analytics;
    private final MarketCatalog catalog;
    private final AccountGuard accounts;

    /** Reads the holdings first, so no database transaction stays open while the prices are fetched. */
    public HoldingsPerformanceResponse performance(AuthenticatedUser principal) {
        accounts.require(principal);
        return value(portfolios.actualPortfolios(principal));
    }

    HoldingsPerformanceResponse value(List<Portfolio> actual) {
        if (actual.isEmpty()) {
            return HoldingsPerformanceResponse.empty();
        }
        HoldingsPerformanceResponse result = analytics.valueHoldings(request(actual));
        if (result == null || !result.isComplete(actual.stream().map(item -> item.getId().toString()).toList())) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT);
        }
        return result;
    }

    private HoldingsValuationRequest request(List<Portfolio> actual) {
        Map<String, Instrument> instruments = catalog.instruments();
        Map<String, String> sectors = actual.stream().flatMap(item -> item.getItems().stream())
            .map(PortfolioItem::getSymbol).distinct()
            .filter(symbol -> instruments.containsKey(symbol) && !instruments.get(symbol).sector().isBlank())
            .collect(Collectors.toMap(symbol -> symbol, symbol -> instruments.get(symbol).sector()));
        List<HoldingsValuationRequest.Portfolio> requested = actual.stream()
            .map(PortfolioPerformanceService::holdingRequest)
            .toList();
        return new HoldingsValuationRequest(requested, sectors);
    }

    static HoldingsValuationRequest.Portfolio holdingRequest(Portfolio item) {
        return new HoldingsValuationRequest.Portfolio(item.getId().toString(), item.getName(),
            item.getItems().stream()
                .map(held -> new HoldingsValuationRequest.Holding(held.getSymbol(), held.getQuantity(),
                    held.getAveragePrice()))
                .toList());
    }
}
