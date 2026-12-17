package com.github.marcel615.quantpilot.portfolio.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

import com.github.marcel615.quantpilot.analysis.dto.response.RecommendationResponse;
import com.github.marcel615.quantpilot.portfolio.dto.Reanalysis;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;

/**
 * The target weights that follow from adding the recommended asset to a plan: the asset gets its recommended weight and
 * the plan keeps its proportions in the rest. Weights are cut to hundredths with the leftover hundredths going to the
 * symbols that lose the most by cutting, so the targets total exactly 100%.
 */
final class ProposalBuilder {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal CENT = new BigDecimal("0.01");

    private ProposalBuilder() {}

    static List<Reanalysis.Weight> current(List<PortfolioItem> plan) {
        return plan.stream()
            .map(item -> new Reanalysis.Weight(item.getSymbol(), item.getTargetWeightPercent(),
                item.getTargetWeightPercent()))
            .toList();
    }

    static List<Reanalysis.Proposal> build(List<PortfolioItem> plan,
        List<RecommendationResponse.Recommendation> recommendations) {
        return recommendations.stream().map(item -> build(plan, item)).toList();
    }

    static Reanalysis.Proposal build(List<PortfolioItem> plan, RecommendationResponse.Recommendation item) {
        String symbol = item.symbol();
        int weight = item.weightPercent();
        String reason = null;
        if (plan.stream().anyMatch(existing -> existing.getSymbol().equals(symbol))) {
            reason = "추천 종목이 이미 투자 계획에 있습니다.";
        } else if (plan.size() + 1 > PortfolioInputValidator.MAX_ITEMS) {
            reason = "투자 계획은 종목을 " + PortfolioInputValidator.MAX_ITEMS + "개까지 담을 수 있어 추천 종목을 더할 수 없습니다.";
        }
        List<BigDecimal> scaled = reason == null ? scale(plan, BigDecimal.valueOf(100 - weight)) : List.of();
        if (reason == null && scaled.stream().anyMatch(value -> value.compareTo(CENT) < 0)) {
            reason = "비중을 줄이면 목표 비중이 0.01% 미만이 되는 종목이 생깁니다.";
        }
        if (reason != null) {
            return new Reanalysis.Proposal(item.profile(), symbol, weight, false, reason, List.of());
        }
        List<Reanalysis.Weight> weights = new ArrayList<>();
        for (int index = 0; index < plan.size(); index++) {
            weights.add(new Reanalysis.Weight(plan.get(index).getSymbol(), plan.get(index).getTargetWeightPercent(),
                scaled.get(index)));
        }
        weights.add(new Reanalysis.Weight(symbol, null, BigDecimal.valueOf(weight).setScale(2)));
        return new Reanalysis.Proposal(item.profile(), symbol, weight, true, null, weights);
    }

    /** Each target weight times {@code share} / 100, in hundredths that add up to {@code share}. */
    private static List<BigDecimal> scale(List<PortfolioItem> plan, BigDecimal share) {
        List<BigDecimal> exact = plan.stream()
            .map(item -> item.getTargetWeightPercent().multiply(share).divide(HUNDRED)).toList();
        List<BigDecimal> cut = exact.stream().map(value -> value.setScale(2, RoundingMode.DOWN)).toList();
        BigDecimal left = share.subtract(cut.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        int extra = left.movePointRight(2).intValueExact();
        List<Integer> order = IntStream.range(0, plan.size()).boxed()
            .sorted(Comparator.comparing((Integer index) -> exact.get(index).subtract(cut.get(index))).reversed()
                .thenComparing(index -> index))
            .toList();
        List<BigDecimal> result = new ArrayList<>(cut);
        for (int rank = 0; rank < extra; rank++) {
            int index = order.get(rank);
            result.set(index, result.get(index).add(CENT));
        }
        return result;
    }
}
