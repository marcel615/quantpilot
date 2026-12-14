package com.github.marcel615.quantpilot.portfolio.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.github.marcel615.quantpilot.analysis.dto.Allocation;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisWeights;
import com.github.marcel615.quantpilot.analysis.dto.request.ComparisonRequest;
import com.github.marcel615.quantpilot.analysis.dto.request.ComparisonScenarioRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.HoldingsPerformanceResponse;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioComparisonResponse;
import com.github.marcel615.quantpilot.analysis.exception.InvalidConditionsException;
import com.github.marcel615.quantpilot.analysis.service.PortfolioComparisonService;
import com.github.marcel615.quantpilot.auth.service.AccountGuard;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.request.InclusionComparisonRequest;
import com.github.marcel615.quantpilot.portfolio.dto.response.InclusionComparisonResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Compares the whole real account with and without new candidates. The base portfolio is the consolidated actual
 * holdings at their current weights, so a symbol held in several portfolios counts once and plans never count. The
 * calculation is the existing portfolio comparison: split-adjusted closes without dividends in USD on the same
 * completed trading days, with the weights held every day.
 */
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class InclusionComparisonService {
    static final String SCENARIO_NAME = "후보 편입";
    private static final int MAX_CANDIDATES = 5;
    private static final String CANDIDATES_FIELD = "scenarios[0].candidates";

    private final AccountGuard accounts;
    private final PortfolioPerformanceService performance;
    private final PortfolioComparisonService comparison;

    public InclusionComparisonResponse compare(AuthenticatedUser principal, InclusionComparisonRequest request) {
        accounts.require(principal);
        validate(request);
        HoldingsPerformanceResponse valued = performance.performance(principal);
        if (valued.consolidated() == null) {
            throw new BusinessException(ErrorCode.PORTFOLIO_NO_HOLDINGS);
        }
        List<Allocation> allocations = valued.consolidated().analysisAllocations();
        if (allocations == null) {
            throw unusableHoldings(valued);
        }
        List<String> held = allocations.stream().map(Allocation::symbol).toList();
        Set<String> heldSet = new HashSet<>(held);
        List<FieldError> overlaps = new ArrayList<>();
        for (int index = 0; index < request.candidates().size(); index++) {
            if (heldSet.contains(request.candidates().get(index).symbol())) {
                overlaps.add(new FieldError("candidates[" + index + "].symbol",
                    "이미 보유한 종목은 신규 후보로 쓸 수 없습니다."));
            }
        }
        if (!overlaps.isEmpty()) {
            throw new InvalidConditionsException(overlaps);
        }
        ComparisonRequest compared = new ComparisonRequest(held, request.period(), "MAX_DRAWDOWN",
            new AnalysisWeights("MANUAL", null, allocations),
            List.of(new ComparisonScenarioRequest(SCENARIO_NAME, "CANDIDATE", null, request.candidates(), null)));
        PortfolioComparisonResponse result;
        try {
            result = comparison.compare(compared);
        } catch (InvalidConditionsException rejected) {
            throw new InvalidConditionsException(rejected.getErrors().stream().map(InclusionComparisonService::userField)
                .toList());
        }
        return new InclusionComparisonResponse(new InclusionComparisonResponse.Holdings(valued.asOf(),
            valued.consolidated().totals().marketValue(), allocations), result);
    }

    private static void validate(InclusionComparisonRequest request) {
        List<FieldError> errors = new ArrayList<>();
        if (request.period() == null || request.period().startDate() == null || request.period().endDate() == null) {
            errors.add(new FieldError("period", "분석 기간의 시작일과 종료일을 입력해 주세요."));
        }
        List<Allocation> candidates = request.candidates();
        if (candidates == null || candidates.isEmpty() || candidates.size() > MAX_CANDIDATES) {
            errors.add(new FieldError("candidates", "신규 후보는 1개 이상 " + MAX_CANDIDATES + "개 이하로 입력해 주세요."));
        } else {
            BigDecimal total = BigDecimal.ZERO;
            Set<String> seen = new HashSet<>();
            for (int index = 0; index < candidates.size(); index++) {
                Allocation candidate = candidates.get(index);
                String field = "candidates[" + index + "]";
                if (candidate == null || candidate.symbol() == null || !seen.add(candidate.symbol())) {
                    errors.add(new FieldError(field + ".symbol", "서로 다른 후보 종목을 입력해 주세요."));
                } else if (candidate.weightPercent() == null || candidate.weightPercent().signum() <= 0
                    || candidate.weightPercent().stripTrailingZeros().scale() > 2) {
                    errors.add(new FieldError(field + ".weightPercent",
                        "후보 비중은 0 초과이고 소수 둘째 자리까지의 숫자여야 합니다."));
                } else {
                    total = total.add(candidate.weightPercent());
                }
            }
            if (errors.isEmpty() && total.compareTo(PortfolioInputValidator.HUNDRED) >= 0) {
                errors.add(new FieldError("candidates", "후보 비중의 합계는 100% 미만이어야 합니다."));
            }
        }
        if (!errors.isEmpty()) {
            throw new InvalidConditionsException(errors);
        }
    }

    private static BusinessException unusableHoldings(HoldingsPerformanceResponse valued) {
        List<String> unpriced = valued.consolidated().unpriced();
        if (!unpriced.isEmpty()) {
            return new BusinessException(ErrorCode.INSUFFICIENT_ANALYSIS_DATA, List.of(new FieldError("holdings",
                "최근 가격을 확인할 수 없는 보유 종목이 있어 비교할 수 없습니다: " + String.join(", ", unpriced))));
        }
        if (valued.consolidated().totals().marketValue().signum() == 0) {
            return new BusinessException(ErrorCode.INSUFFICIENT_ANALYSIS_DATA, List.of(new FieldError("holdings",
                "보유 자산의 평가금액이 0이어서 현재 비중을 정할 수 없습니다.")));
        }
        return new InvalidConditionsException(List.of(new FieldError("holdings",
            "서로 다른 보유 종목이 40개를 넘어 비교할 수 없습니다. 보유 자산을 정리한 뒤 다시 시도해 주세요.")));
    }

    /** Names the field of the request of this screen instead of the one of the portfolio comparison. */
    private static FieldError userField(FieldError error) {
        String field = error.field().startsWith(CANDIDATES_FIELD)
            ? "candidates" + error.field().substring(CANDIDATES_FIELD.length()).replace(".symbol", ".symbol")
            : error.field().startsWith("scenarios[0]") ? "candidates" : error.field();
        return new FieldError(field, error.message());
    }
}
