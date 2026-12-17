package com.github.marcel615.quantpilot.portfolio.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.github.marcel615.quantpilot.analysis.dto.response.RecommendationResponse;
import com.github.marcel615.quantpilot.portfolio.dto.response.PortfolioResponse;
import com.github.marcel615.quantpilot.portfolio.entity.ReanalysisStatus;

/** The review of the target weights of an investment plan with today's data, and the decision about its outcome. */
public final class Reanalysis {
    private Reanalysis() {}

    public record Request(String startDate, String endDate) {}

    /** {@code decision} is APPROVE (with the {@code profile} whose composition replaces the targets) or REJECT. */
    public record Decision(String decision, String profile) {}

    /** The weight of a symbol before and after a proposal; a symbol the plan lacks has no current weight. */
    public record Weight(String symbol, BigDecimal currentPercent, BigDecimal proposedPercent) {}

    /** The targets that follow from adding the recommended asset of a profile; why it cannot be applied if it cannot. */
    public record Proposal(
        String profile,
        String symbol,
        int weightPercent,
        boolean applicable,
        String unavailableReason,
        List<Weight> weights
    ) {}

    /** What was analyzed and answered; the plan weights are those of the analyzed revision. */
    public record Result(
        RecommendationResponse recommendation,
        List<Weight> current,
        List<Proposal> proposals
    ) {}

    public record Detail(
        UUID id,
        ReanalysisStatus status,
        int baseRevision,
        LocalDate periodStart,
        LocalDate periodEnd,
        String chosenProfile,
        Instant createdAt,
        Instant decidedAt,
        Result result
    ) {}

    /** The pending analysis of a plan, if there is one. */
    public record Pending(Detail reanalysis) {}

    /** The decided analysis and the plan after it; the plan is unchanged unless the analysis was approved. */
    public record Outcome(Detail reanalysis, PortfolioResponse portfolio) {}
}
