package com.github.marcel615.quantpilot.portfolio.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.service.AccountGuard;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.History;
import com.github.marcel615.quantpilot.portfolio.dto.response.PortfolioResponse;
import com.github.marcel615.quantpilot.portfolio.entity.ChangeReason;
import com.github.marcel615.quantpilot.portfolio.entity.Portfolio;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRepository;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRevisionRepository;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRevisionRepository.Revision;
import com.github.marcel615.quantpilot.portfolio.repository.ReanalysisRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records and reads the saved states of portfolios. Recording happens in the transaction of the change itself, so a
 * change and its history are saved together or not at all.
 */
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class PortfolioHistoryService {
    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 50;
    private static final int DECIDED_LIMIT = 20;

    private final PortfolioRepository portfolios;
    private final PortfolioRevisionRepository revisions;
    private final ReanalysisRepository reanalyses;
    private final AccountGuard accounts;

    /** Saves the state after a change; call it inside the transaction that makes the change. */
    void record(UUID portfolioId, ChangeReason reason, String memo, String name, List<PortfolioItem> items,
        UUID reanalysisId, Instant at) {
        revisions.add(portfolioId, reason, memo, name, reanalysisId, items, at);
    }

    @Transactional(readOnly = true)
    public History.Page history(AuthenticatedUser principal, UUID id, Integer before, Integer limit) {
        accounts.require(principal);
        Portfolio portfolio = portfolios.findByIdAndUserId(id, principal.id())
            .orElseThrow(() -> new BusinessException(ErrorCode.PORTFOLIO_NOT_FOUND));
        int size = limit == null ? DEFAULT_LIMIT : limit;
        List<FieldError> errors = new ArrayList<>();
        if (size < 1 || size > MAX_LIMIT) {
            errors.add(new FieldError("limit", "한 번에 1개 이상 " + MAX_LIMIT + "개 이하로 조회할 수 있습니다."));
        }
        if (before != null && before < 1) {
            errors.add(new FieldError("before", "이력 번호는 1 이상이어야 합니다."));
        }
        if (!errors.isEmpty()) {
            throw PortfolioInputValidator.invalid(errors);
        }
        // One more than shown: the oldest of those is what the last shown revision is compared with.
        List<Revision> rows = revisions.page(id, before, size + 1);
        boolean more = rows.size() > size;
        int shown = Math.min(size, rows.size());
        int latest = revisions.latestNumber(id);
        List<History.Revision> result = new ArrayList<>();
        for (int index = 0; index < shown; index++) {
            Revision revision = rows.get(index);
            Revision previous = index + 1 < rows.size() ? rows.get(index + 1) : null;
            result.add(describe(revision, previous, revision.number() == latest));
        }
        List<History.ReanalysisEntry> decided = before != null ? List.of()
            : reanalyses.decided(id, DECIDED_LIMIT).stream()
                .map(item -> new History.ReanalysisEntry(item.id(), item.status(), item.periodStart(),
                    item.periodEnd(), item.chosenProfile(), item.createdAt(), item.decidedAt()))
                .toList();
        return new History.Page(PortfolioResponse.from(portfolio), result, decided,
            more ? result.get(result.size() - 1).number() : null);
    }

    private static History.Revision describe(Revision revision, Revision previous, boolean current) {
        boolean first = previous == null;
        List<History.Change> changes = first ? List.of() : changes(previous.items(), revision.items());
        String previousName = first || previous.name().equals(revision.name()) ? null : previous.name();
        return new History.Revision(revision.number(), revision.reason(), revision.memo(), revision.name(),
            previousName, revision.createdAt(), revision.reanalysisId(), current, revision.number() == 1,
            revision.items().stream().map(PortfolioResponse.Item::from).toList(), changes);
    }

    /** The symbols whose item differs between two states: those of the new state first, then those it dropped. */
    static List<History.Change> changes(List<PortfolioItem> before, List<PortfolioItem> after) {
        Map<String, PortfolioItem> previous = new LinkedHashMap<>();
        before.forEach(item -> previous.put(item.getSymbol(), item));
        List<History.Change> result = new ArrayList<>();
        for (PortfolioItem item : after) {
            PortfolioItem old = previous.remove(item.getSymbol());
            if (old == null || !same(old, item)) {
                result.add(new History.Change(item.getSymbol(), old == null ? null : PortfolioResponse.Item.from(old),
                    PortfolioResponse.Item.from(item)));
            }
        }
        previous.values().forEach(item -> result.add(
            new History.Change(item.getSymbol(), PortfolioResponse.Item.from(item), null)));
        return result;
    }

    /** Whether the two states hold the same items, whatever their order. */
    static boolean sameItems(List<PortfolioItem> first, List<PortfolioItem> second) {
        return first.size() == second.size() && changes(first, second).isEmpty();
    }

    private static boolean same(PortfolioItem first, PortfolioItem second) {
        return equal(first.getTargetWeightPercent(), second.getTargetWeightPercent())
            && equal(first.getQuantity(), second.getQuantity())
            && equal(first.getAveragePrice(), second.getAveragePrice());
    }

    private static boolean equal(BigDecimal first, BigDecimal second) {
        return Objects.equals(first, second) || first != null && second != null && first.compareTo(second) == 0;
    }
}
