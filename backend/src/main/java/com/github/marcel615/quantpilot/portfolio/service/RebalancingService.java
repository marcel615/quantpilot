package com.github.marcel615.quantpilot.portfolio.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.dto.response.HoldingsPerformanceResponse;
import com.github.marcel615.quantpilot.auth.service.AccountGuard;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.Rebalancing;
import com.github.marcel615.quantpilot.portfolio.entity.Portfolio;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioKind;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRepository;
import com.github.marcel615.quantpilot.portfolio.repository.WeightRangeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("postgres")
@RequiredArgsConstructor
public class RebalancingService {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000000");

    private final AccountGuard accounts;
    private final PortfolioRepository portfolios;
    private final WeightRangeRepository ranges;
    private final PortfolioPerformanceService performance;
    private final AnalyticsClient analytics;

    public Rebalancing.Report compare(AuthenticatedUser user, UUID actualId, UUID planId, Rebalancing.Amounts amounts) {
        accounts.require(user);
        Pair pair = pair(user, actualId, planId);
        validateAmount(amounts.contribution(), "contribution", MAX_AMOUNT);
        validateAmount(amounts.withdrawal(), "withdrawal", MAX_AMOUNT);
        var request = new Rebalancing.Calculation(PortfolioPerformanceService.holdingRequest(pair.actual()),
            pair.targets(), amounts.contribution(), amounts.withdrawal());
        Rebalancing.Report report = analytics.rebalance(request);
        Set<String> symbols = new LinkedHashSet<>(pair.targets().keySet());
        pair.actual().getItems().forEach(item -> symbols.add(item.getSymbol()));
        if (!complete(report, symbols)) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT);
        }
        return report;
    }

    @Transactional(readOnly = true)
    public Rebalancing.Ranges ranges(AuthenticatedUser user, UUID actualId, UUID planId) {
        accounts.require(user);
        Pair pair = pair(user, actualId, planId);
        Map<String, BigDecimal> selected = ranges.forUser(user.id()).stream()
            .filter(row -> row.actualId().equals(actualId) && row.planId().equals(planId))
            .filter(row -> pair.targets().containsKey(row.symbol()))
            .collect(Collectors.toMap(WeightRangeRepository.Entry::symbol, WeightRangeRepository.Entry::tolerance));
        return new Rebalancing.Ranges(selected);
    }

    @Transactional
    public Rebalancing.Ranges save(AuthenticatedUser user, UUID actualId, UUID planId, Rebalancing.Ranges request) {
        accounts.lock(user);
        Pair pair = pair(user, actualId, planId);
        var tolerances = request.tolerances();
        if (tolerances == null || !pair.targets().keySet().containsAll(tolerances.keySet())) {
            throw invalid("tolerances", "투자 계획에 등록된 종목의 허용 범위만 저장할 수 있습니다.");
        }
        tolerances.forEach((symbol, value) -> validateAmount(value, "tolerances." + symbol, HUNDRED));
        ranges.replace(actualId, planId, tolerances);
        return new Rebalancing.Ranges(tolerances);
    }

    /** Dedupe the configured actual portfolios and value them in one request when the alerts screen refreshes. */
    public Rebalancing.Alerts alerts(AuthenticatedUser user) {
        accounts.require(user);
        List<WeightRangeRepository.Entry> settings = ranges.forUser(user.id());
        if (settings.isEmpty()) {
            return new Rebalancing.Alerts(null, List.of(), List.of());
        }
        Map<UUID, Portfolio> owned = owned(user);
        Map<UUID, Map<String, BigDecimal>> plans = new HashMap<>();
        for (var setting : settings) {
            Portfolio plan = owned.get(setting.planId());
            if (plan != null) {
                plans.computeIfAbsent(plan.getId(), unused -> targets(plan));
            }
        }
        List<WeightRangeRepository.Entry> active = settings.stream()
            .filter(row -> owned.containsKey(row.actualId()))
            .filter(row -> plans.getOrDefault(row.planId(), Map.of()).containsKey(row.symbol()))
            .toList();
        var valuation = performance.value(active.stream().map(row -> owned.get(row.actualId())).distinct().toList());
        Map<String, HoldingsPerformanceResponse.PortfolioPerformance> byId = valuation.portfolios().stream()
            .collect(Collectors.toMap(HoldingsPerformanceResponse.PortfolioPerformance::id, Function.identity()));
        Map<String, Map<String, BigDecimal>> weights = currentWeights(byId.values());
        var unavailable = new LinkedHashSet<String>();
        var notices = new ArrayList<Rebalancing.Alert>();
        for (var setting : active) {
            var current = byId.get(setting.actualId().toString());
            var portfolioWeights = weights.get(current.id());
            if (portfolioWeights == null) {
                unavailable.add(current.name());
                continue;
            }
            BigDecimal weight = portfolioWeights.getOrDefault(setting.symbol(), BigDecimal.ZERO);
            BigDecimal target = plans.get(setting.planId()).get(setting.symbol());
            BigDecimal lower = target.subtract(setting.tolerance()).max(BigDecimal.ZERO);
            BigDecimal upper = target.add(setting.tolerance()).min(HUNDRED);
            if (weight.compareTo(lower) < 0 || weight.compareTo(upper) > 0) {
                notices.add(new Rebalancing.Alert(setting.actualId(), current.name(),
                    owned.get(setting.planId()).getName(), setting.symbol(), weight, target, lower, upper));
            }
        }
        return new Rebalancing.Alerts(valuation.asOf(), List.copyOf(unavailable), notices);
    }

    private static Map<String, Map<String, BigDecimal>> currentWeights(
        Collection<HoldingsPerformanceResponse.PortfolioPerformance> current
    ) {
        return current.stream()
            .filter(item -> item.unpriced().isEmpty() && item.totals().marketValue() != null
                && item.totals().marketValue().signum() > 0)
            .filter(item -> item.holdings().stream().allMatch(holding ->
                holding != null && holding.weightPercent() != null && Boolean.FALSE.equals(holding.stalePrice())))
            .collect(Collectors.toMap(HoldingsPerformanceResponse.PortfolioPerformance::id,
                item -> item.holdings().stream().collect(Collectors.toMap(
                    HoldingsPerformanceResponse.Holding::symbol, HoldingsPerformanceResponse.Holding::weightPercent))));
    }

    private static boolean complete(Rebalancing.Report report, Set<String> symbols) {
        if (report == null || report.asOf() == null || !"USD".equals(report.currency())
            || report.scenarios() == null || report.staleSymbols() == null
            || !symbols.containsAll(report.staleSymbols())) {
            return false;
        }
        Set<Rebalancing.Mode> modes = EnumSet.noneOf(Rebalancing.Mode.class);
        for (Rebalancing.Scenario scenario : report.scenarios()) {
            if (scenario == null || scenario.mode() == null || !modes.add(scenario.mode()) || scenario.rows() == null
                || scenario.cashRaised() == null || scenario.cashShortfall() == null
                || scenario.rows().size() != symbols.size()
                || scenario.rows().stream().anyMatch(row -> row == null || row.targetWeightPercent() == null
                    || row.buyAmount() == null || row.sellAmount() == null || row.realizedPnl() == null)
                || !symbols.equals(scenario.rows().stream().map(Rebalancing.Row::symbol).collect(Collectors.toSet()))) {
                return false;
            }
        }
        return modes.size() == Rebalancing.Mode.values().length;
    }

    private Pair pair(AuthenticatedUser user, UUID actualId, UUID planId) {
        var owned = owned(user);
        Portfolio actual = owned.get(actualId);
        Portfolio plan = owned.get(planId);
        if (actual == null || plan == null) {
            throw new BusinessException(ErrorCode.PORTFOLIO_NOT_FOUND);
        }
        if (actual.getKind() != PortfolioKind.ACTUAL || plan.getKind() != PortfolioKind.PLAN) {
            throw invalid("portfolios", "실제 투자와 투자 계획을 각각 선택해 주세요.");
        }
        return new Pair(actual, targets(plan));
    }

    private Map<UUID, Portfolio> owned(AuthenticatedUser user) {
        return portfolios.findAllWithItems(user.id()).stream()
            .collect(Collectors.toMap(Portfolio::getId, Function.identity()));
    }

    private static Map<String, BigDecimal> targets(Portfolio plan) {
        return plan.getItems().stream().collect(Collectors.toMap(PortfolioItem::getSymbol,
            item -> Objects.requireNonNull(item.getTargetWeightPercent())));
    }

    private static void validateAmount(BigDecimal value, String field, BigDecimal maximum) {
        if (value == null || value.signum() < 0 || value.compareTo(maximum) > 0
            || value.stripTrailingZeros().scale() > 2) {
            throw invalid(field, "허용 범위 내에서 소수 둘째 자리까지 입력해 주세요.");
        }
    }

    private static BusinessException invalid(String field, String message) {
        return new BusinessException(ErrorCode.PORTFOLIO_INVALID_REBALANCING, List.of(new FieldError(field, message)));
    }

    private record Pair(Portfolio actual, Map<String, BigDecimal> targets) {}
}
