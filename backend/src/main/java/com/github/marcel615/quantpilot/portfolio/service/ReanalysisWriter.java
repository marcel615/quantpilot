package com.github.marcel615.quantpilot.portfolio.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.marcel615.quantpilot.auth.service.AccountGuard;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.Reanalysis;
import com.github.marcel615.quantpilot.portfolio.dto.response.PortfolioResponse;
import com.github.marcel615.quantpilot.portfolio.entity.ChangeReason;
import com.github.marcel615.quantpilot.portfolio.entity.Portfolio;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioKind;
import com.github.marcel615.quantpilot.portfolio.entity.ReanalysisStatus;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRepository;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRevisionRepository;
import com.github.marcel615.quantpilot.portfolio.repository.ReanalysisRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The writes of a reanalysis. Each runs in one transaction under the account lock, so the analysis it saved or the
 * plan it changed is checked against the revision of the plan at the moment of writing.
 */
@Component
@Profile("postgres")
@RequiredArgsConstructor
public class ReanalysisWriter {
    private static final List<String> PROFILES = List.of("RETURN", "BALANCED", "STABILITY");
    private static final java.util.Map<String, String> PROFILE_LABELS = java.util.Map.of(
        "RETURN", "수익 추구형", "BALANCED", "균형형", "STABILITY", "안정 추구형");

    private final AccountGuard accounts;
    private final PortfolioRepository portfolios;
    private final PortfolioRevisionRepository revisions;
    private final ReanalysisRepository reanalyses;
    private final PortfolioHistoryService history;
    private final ObjectMapper json;
    private final Clock clock;

    /** Saves the analysis as the undecided one of the plan, unless the plan changed while it was computed. */
    @Transactional
    public Reanalysis.Detail savePending(AuthenticatedUser principal, UUID planId, int baseRevision, LocalDate start,
        LocalDate end, Reanalysis.Result result) {
        accounts.lock(principal);
        requirePlan(principal, planId);
        if (revisions.latestNumber(planId) != baseRevision) {
            throw new BusinessException(ErrorCode.PORTFOLIO_CHANGED_SINCE_ANALYSIS);
        }
        UUID id = UUID.randomUUID();
        reanalyses.replacePending(id, planId, baseRevision, start, end, write(result), clock.instant());
        return detail(reanalyses.find(id, planId).orElseThrow());
    }

    @Transactional
    public Reanalysis.Outcome decide(AuthenticatedUser principal, UUID planId, UUID id, Reanalysis.Decision decision) {
        accounts.lock(principal);
        Portfolio plan = requirePlan(principal, planId);
        ReanalysisRepository.Row row = reanalyses.find(id, planId)
            .orElseThrow(() -> new BusinessException(ErrorCode.PORTFOLIO_REANALYSIS_NOT_FOUND));
        String choice = decision == null ? null : decision.decision();
        boolean approve = "APPROVE".equals(choice);
        if (!approve && !"REJECT".equals(choice)) {
            throw PortfolioInputValidator.invalid(List.of(new FieldError("decision", "APPROVE 또는 REJECT여야 합니다.")));
        }
        if (approve && (decision.profile() == null || !PROFILES.contains(decision.profile()))) {
            throw PortfolioInputValidator.invalid(List.of(new FieldError("profile",
                "적용할 추천 유형을 RETURN, BALANCED, STABILITY 중에서 선택해 주세요.")));
        }
        if (row.summary().status() != ReanalysisStatus.PENDING) {
            throw new BusinessException(ErrorCode.PORTFOLIO_REANALYSIS_DECIDED);
        }
        Instant now = clock.instant();
        if (!approve) {
            reanalyses.decide(id, ReanalysisStatus.REJECTED, null, now);
            return new Reanalysis.Outcome(detail(reanalyses.find(id, planId).orElseThrow()),
                PortfolioResponse.from(plan));
        }
        if (revisions.latestNumber(planId) != row.summary().baseRevision()) {
            throw new BusinessException(ErrorCode.PORTFOLIO_CHANGED_SINCE_ANALYSIS);
        }
        Reanalysis.Proposal proposal = read(row.result()).proposals().stream()
            .filter(item -> item.profile().equals(decision.profile())).findFirst()
            .orElseThrow(() -> new BusinessException(ErrorCode.PORTFOLIO_PROPOSAL_NOT_APPLICABLE,
                List.of(new FieldError("profile", "재분석 결과에 없는 추천 유형입니다."))));
        if (!proposal.applicable()) {
            throw new BusinessException(ErrorCode.PORTFOLIO_PROPOSAL_NOT_APPLICABLE,
                List.of(new FieldError("profile", proposal.unavailableReason())));
        }
        List<PortfolioItem> items = proposal.weights().stream()
            .map(weight -> PortfolioItem.planned(weight.symbol(), weight.proposedPercent())).toList();
        plan.replace(plan.getName(), items, now);
        history.record(planId, ChangeReason.REANALYSIS,
            "재분석 승인 · " + PROFILE_LABELS.get(proposal.profile()) + " · " + proposal.symbol() + " "
                + proposal.weightPercent() + "%",
            plan.getName(), items, id, now);
        reanalyses.decide(id, ReanalysisStatus.APPROVED, proposal.profile(), now);
        return new Reanalysis.Outcome(detail(reanalyses.find(id, planId).orElseThrow()), PortfolioResponse.from(plan));
    }

    public Reanalysis.Detail detail(ReanalysisRepository.Row row) {
        ReanalysisRepository.Summary summary = row.summary();
        return new Reanalysis.Detail(summary.id(), summary.status(), summary.baseRevision(), summary.periodStart(),
            summary.periodEnd(), summary.chosenProfile(), summary.createdAt(), summary.decidedAt(),
            read(row.result()));
    }

    private Portfolio requirePlan(AuthenticatedUser principal, UUID planId) {
        Portfolio plan = portfolios.findByIdAndUserId(planId, principal.id())
            .orElseThrow(() -> new BusinessException(ErrorCode.PORTFOLIO_NOT_FOUND));
        if (plan.getKind() != PortfolioKind.PLAN) {
            throw new BusinessException(ErrorCode.PORTFOLIO_REANALYSIS_ONLY_PLAN);
        }
        return plan;
    }

    private String write(Reanalysis.Result result) {
        try {
            return json.writeValueAsString(result);
        } catch (JsonProcessingException exception) {
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, exception);
        }
    }

    private Reanalysis.Result read(String saved) {
        try {
            return json.readValue(saved, Reanalysis.Result.class);
        } catch (JsonProcessingException exception) {
            throw new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, exception);
        }
    }
}
