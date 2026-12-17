package com.github.marcel615.quantpilot.portfolio.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.response.RecommendationResponse;
import com.github.marcel615.quantpilot.portfolio.dto.Reanalysis;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("재분석 추천안의 목표 비중 계산")
class ProposalBuilderTest {
    private static PortfolioItem item(String symbol, String weight) {
        return PortfolioItem.planned(symbol, new BigDecimal(weight));
    }

    private static RecommendationResponse.Recommendation recommend(String symbol, int weight) {
        return new RecommendationResponse.Recommendation("BALANCED", symbol, weight, 1, 1, null, null, List.of());
    }

    private static BigDecimal total(Reanalysis.Proposal proposal) {
        return proposal.weights().stream().map(Reanalysis.Weight::proposedPercent)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    @DisplayName("기존 비중을 같은 비율로 줄이고 추천 종목을 더해 합계를 정확히 100%로 맞춘다")
    void keepsProportionsAndTotals100() {
        Reanalysis.Proposal proposal = ProposalBuilder.build(
            List.of(item("A", "33.33"), item("B", "33.33"), item("C", "33.34")), recommend("Z", 15));

        assertThat(proposal.applicable()).isTrue();
        assertThat(total(proposal)).isEqualByComparingTo("100");
        assertThat(proposal.weights()).hasSize(4);
        assertThat(proposal.weights().get(3).symbol()).isEqualTo("Z");
        assertThat(proposal.weights().get(3).currentPercent()).isNull();
        assertThat(proposal.weights().get(3).proposedPercent()).isEqualByComparingTo("15");
        // 33.33 * 0.85 = 28.3305 and 33.34 * 0.85 = 28.339: the leftover hundredth goes to the largest remainder.
        assertThat(proposal.weights().get(0).proposedPercent()).isEqualByComparingTo("28.33");
        assertThat(proposal.weights().get(2).proposedPercent()).isEqualByComparingTo("28.34");
        assertThat(proposal.weights().get(0).proposedPercent().scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("이미 있는 종목이거나 종목 수 한도를 넘으면 적용할 수 없다고 이유를 알린다")
    void explainsWhyNotApplicable() {
        Reanalysis.Proposal held = ProposalBuilder.build(List.of(item("A", "50"), item("B", "50")), recommend("A", 10));
        assertThat(held.applicable()).isFalse();
        assertThat(held.unavailableReason()).contains("이미");
        assertThat(held.weights()).isEmpty();

        List<PortfolioItem> full = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            full.add(item("S" + index, index == 0 ? "98.05" : "0.05"));
        }
        Reanalysis.Proposal over = ProposalBuilder.build(full, recommend("Z", 10));
        assertThat(over.applicable()).isFalse();
        assertThat(over.unavailableReason()).contains("40개");
    }

    @Test
    @DisplayName("줄인 비중이 0.01% 미만이 되는 종목이 있으면 적용할 수 없다고 알린다")
    void refusesWeightsBelowOneHundredth() {
        // 38 symbols of 0.01% and one of 99.62%: scaled by 90% each tiny one is 0.009 and only 9 hundredths are left.
        List<PortfolioItem> plan = new ArrayList<>();
        plan.add(item("BIG", "99.62"));
        for (int index = 0; index < 38; index++) {
            plan.add(item("T" + index, "0.01"));
        }
        Reanalysis.Proposal proposal = ProposalBuilder.build(plan, recommend("Z", 10));
        assertThat(proposal.applicable()).isFalse();
        assertThat(proposal.unavailableReason()).contains("0.01%");
    }
}
