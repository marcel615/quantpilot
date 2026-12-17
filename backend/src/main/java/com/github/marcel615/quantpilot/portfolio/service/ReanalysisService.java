package com.github.marcel615.quantpilot.portfolio.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

import com.github.marcel615.quantpilot.analysis.dto.Allocation;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisPeriod;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisWeights;
import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.RecommendationResponse;
import com.github.marcel615.quantpilot.analysis.service.RecommendationService;
import com.github.marcel615.quantpilot.auth.service.AccountGuard;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.Reanalysis;
import com.github.marcel615.quantpilot.portfolio.entity.Portfolio;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioKind;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRepository;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRevisionRepository;
import com.github.marcel615.quantpilot.portfolio.repository.ReanalysisRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Reviews the target weights of an investment plan with the recommendation analysis of today's prices. The analysis is
 * computed before any transaction opens, saved as the plan's undecided analysis, and changes the plan only when the
 * user approves one of its proposals; rejecting it leaves the targets as they are.
 */
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class ReanalysisService {
    private final AccountGuard accounts;
    private final PortfolioRepository portfolios;
    private final PortfolioRevisionRepository revisions;
    private final ReanalysisRepository reanalyses;
    private final RecommendationService recommendations;
    private final ReanalysisWriter writer;

    public Reanalysis.Detail analyze(AuthenticatedUser principal, UUID planId, Reanalysis.Request given) {
        accounts.require(principal);
        Reanalysis.Request request = given == null ? new Reanalysis.Request(null, null) : given;
        Portfolio plan = plan(principal, planId);
        int baseRevision = revisions.latestNumber(planId);
        List<PortfolioItem> items = List.copyOf(plan.getItems());
        ConditionsRequest conditions = new ConditionsRequest(
            items.stream().map(PortfolioItem::getSymbol).toList(),
            new AnalysisPeriod(request.startDate(), request.endDate()),
            "MAX_DRAWDOWN",
            new AnalysisWeights("MANUAL", null, items.stream()
                .map(item -> new Allocation(item.getSymbol(), item.getTargetWeightPercent())).toList()));
        RecommendationResponse recommendation = recommendations.recommend(conditions);
        List<Reanalysis.Proposal> proposals = "OK".equals(recommendation.status())
            ? ProposalBuilder.build(items, recommendation.recommendations()) : List.of();
        return writer.savePending(principal, planId, baseRevision, date(request.startDate()), date(request.endDate()),
            new Reanalysis.Result(recommendation, ProposalBuilder.current(items), proposals));
    }

    public Reanalysis.Pending pending(AuthenticatedUser principal, UUID planId) {
        accounts.require(principal);
        plan(principal, planId);
        return new Reanalysis.Pending(reanalyses.pending(planId).map(writer::detail).orElse(null));
    }

    public Reanalysis.Detail get(AuthenticatedUser principal, UUID planId, UUID id) {
        accounts.require(principal);
        plan(principal, planId);
        return reanalyses.find(id, planId).map(writer::detail)
            .orElseThrow(() -> new BusinessException(ErrorCode.PORTFOLIO_REANALYSIS_NOT_FOUND));
    }

    public Reanalysis.Outcome decide(AuthenticatedUser principal, UUID planId, UUID id,
        Reanalysis.Decision decision) {
        return writer.decide(principal, planId, id, decision);
    }

    private Portfolio plan(AuthenticatedUser principal, UUID planId) {
        Portfolio plan = portfolios.findByIdAndUserId(planId, principal.id())
            .orElseThrow(() -> new BusinessException(ErrorCode.PORTFOLIO_NOT_FOUND));
        if (plan.getKind() != PortfolioKind.PLAN) {
            throw new BusinessException(ErrorCode.PORTFOLIO_REANALYSIS_ONLY_PLAN);
        }
        return plan;
    }

    /** The analysis service has already accepted the dates, so they parse. */
    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException | NullPointerException unreadable) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT, unreadable);
        }
    }
}
