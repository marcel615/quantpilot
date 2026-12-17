package com.github.marcel615.quantpilot.portfolio.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.auth.service.AccountGuard;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.FollowUp;
import com.github.marcel615.quantpilot.portfolio.entity.Portfolio;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioKind;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRepository;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRevisionRepository;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRevisionRepository.Revision;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * What a change turned out to be worth: the composition before a revision, kept as it was, against the revision's own
 * composition, from the change to the next one. The stored states are read first, so no transaction stays open while
 * Analytics reads the prices.
 */
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class FollowUpService {
    private final AccountGuard accounts;
    private final PortfolioRepository portfolios;
    private final PortfolioRevisionRepository revisions;
    private final AnalyticsClient analytics;

    public FollowUp.Result compare(AuthenticatedUser principal, UUID id, int number) {
        accounts.require(principal);
        Portfolio portfolio = portfolios.findByIdAndUserId(id, principal.id())
            .orElseThrow(() -> new BusinessException(ErrorCode.PORTFOLIO_NOT_FOUND));
        if (number < 1 || number > revisions.latestNumber(id)) {
            throw new BusinessException(ErrorCode.PORTFOLIO_REVISION_NOT_FOUND);
        }
        if (number == 1) {
            throw new BusinessException(ErrorCode.PORTFOLIO_NO_PREVIOUS_REVISION);
        }
        Map<Integer, Revision> pair = revisions.forNumbers(id, List.of(number - 1, number));
        Revision before = pair.get(number - 1);
        Revision after = pair.get(number);
        if (before == null || after == null) {
            throw new BusinessException(ErrorCode.PORTFOLIO_REVISION_NOT_FOUND);
        }
        if (PortfolioHistoryService.sameItems(before.items(), after.items())) {
            throw new BusinessException(ErrorCode.PORTFOLIO_REVISION_NOT_COMPARABLE);
        }
        Instant until = revisions.createdAt(id, number + 1).orElse(null);
        String basis = portfolio.getKind() == PortfolioKind.ACTUAL ? "QUANTITY" : "WEIGHT";
        FollowUp.Report report = analytics.followUp(new FollowUp.Calculation(basis, positions(before.items()),
            positions(after.items()), after.createdAt(), until));
        if (report == null || !report.isComplete(basis)) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT);
        }
        return new FollowUp.Result(number, after.createdAt(), until, report);
    }

    private static List<FollowUp.Position> positions(List<PortfolioItem> items) {
        return items.stream()
            .map(item -> new FollowUp.Position(item.getSymbol(), item.getTargetWeightPercent(), item.getQuantity()))
            .toList();
    }
}
