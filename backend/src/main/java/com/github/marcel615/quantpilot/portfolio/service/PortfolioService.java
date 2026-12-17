package com.github.marcel615.quantpilot.portfolio.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.github.marcel615.quantpilot.auth.service.AccountGuard;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.request.ConversionRequest;
import com.github.marcel615.quantpilot.portfolio.dto.request.PortfolioRequest;
import com.github.marcel615.quantpilot.portfolio.dto.request.PortfolioUpdateRequest;
import com.github.marcel615.quantpilot.portfolio.dto.response.PortfolioResponse;
import com.github.marcel615.quantpilot.portfolio.entity.ChangeReason;
import com.github.marcel615.quantpilot.portfolio.entity.Portfolio;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioKind;
import com.github.marcel615.quantpilot.portfolio.repository.PortfolioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Investment plans and actual holdings of the user of the session. An id of another user is reported as not found.
 *
 * <p>Every write locks the account first, so the writes of one user run one after another: the limit and the name
 * checks cannot be passed twice by concurrent requests, and a plan is converted at most once.
 */
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class PortfolioService {
    static final int MAX_PORTFOLIOS = 20;
    private static final String CONVERTED_SUFFIX = " (실제)";

    private final PortfolioRepository portfolios;
    private final PortfolioInputValidator validator;
    private final AccountGuard accounts;
    private final PortfolioHistoryService history;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<PortfolioResponse> list(AuthenticatedUser principal) {
        accounts.require(principal);
        return portfolios.findAllWithItems(principal.id()).stream().map(PortfolioResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public PortfolioResponse get(AuthenticatedUser principal, UUID id) {
        accounts.require(principal);
        return PortfolioResponse.from(find(principal, id));
    }

    @Transactional
    public PortfolioResponse create(AuthenticatedUser principal, PortfolioRequest request) {
        accounts.require(principal);
        List<FieldError> errors = new ArrayList<>();
        PortfolioKind kind = kind(request.kind(), errors);
        String name = validator.name(request.name(), errors);
        List<PortfolioItem> items = kind == null ? List.of() : validator.items(kind, "items", request.items(), errors);
        if (!errors.isEmpty()) {
            throw PortfolioInputValidator.invalid(errors);
        }
        accounts.lock(principal);
        if (portfolios.countByUserId(principal.id()) >= MAX_PORTFOLIOS) {
            throw new BusinessException(ErrorCode.PORTFOLIO_LIMIT_EXCEEDED);
        }
        requireFreeName(principal, name, null);
        Instant now = clock.instant();
        // Flushed before the history row that refers to it.
        Portfolio created = portfolios.saveAndFlush(new Portfolio(principal.id(), kind, name, items, now));
        history.record(created.getId(), ChangeReason.CREATED, null, name, items, null, now);
        return PortfolioResponse.from(created);
    }

    @Transactional
    public PortfolioResponse update(AuthenticatedUser principal, UUID id, PortfolioUpdateRequest request) {
        accounts.lock(principal);
        Portfolio portfolio = find(principal, id);
        List<FieldError> errors = new ArrayList<>();
        String name = validator.name(request.name(), errors);
        List<PortfolioItem> items = validator.items(portfolio.getKind(), "items", request.items(), errors);
        ChangeReason reason = validator.reason(portfolio.getKind(), request.reason(), errors);
        String memo = validator.memo(request.memo(), errors);
        if (!errors.isEmpty()) {
            throw PortfolioInputValidator.invalid(errors);
        }
        requireFreeName(principal, name, id);
        // A save that changes nothing leaves no history entry.
        boolean changed = !portfolio.getName().equals(name)
            || !PortfolioHistoryService.sameItems(portfolio.getItems(), items);
        Instant now = clock.instant();
        portfolio.replace(name, items, now);
        if (changed) {
            history.record(portfolio.getId(), reason, memo, name, items, null, now);
        }
        return PortfolioResponse.from(portfolio);
    }

    /** Deleting an actual portfolio frees the plan it was converted from for a new conversion. */
    @Transactional
    public void delete(AuthenticatedUser principal, UUID id) {
        accounts.lock(principal);
        portfolios.delete(find(principal, id));
    }

    /**
     * Turns a plan into a new actual portfolio. The plan stays and is marked as converted, so converting it again is
     * refused until that actual portfolio is deleted. Every symbol of the plan needs its real quantity and average
     * price, because the plan only holds target weights and a saved recommendation is not a purchase.
     */
    @Transactional
    public PortfolioResponse convert(AuthenticatedUser principal, UUID id, ConversionRequest request) {
        accounts.lock(principal);
        Portfolio plan = find(principal, id);
        if (plan.getKind() != PortfolioKind.PLAN) {
            throw new BusinessException(ErrorCode.PORTFOLIO_NOT_A_PLAN);
        }
        if (plan.getConvertedPortfolioId() != null) {
            throw new BusinessException(ErrorCode.PORTFOLIO_ALREADY_CONVERTED);
        }
        List<FieldError> errors = new ArrayList<>();
        String name = request.name() == null || request.name().isBlank()
            ? defaultName(plan.getName()) : validator.name(request.name(), errors);
        List<PortfolioItem> held = validator.items(PortfolioKind.ACTUAL, "holdings", request.holdings(), errors);
        if (errors.isEmpty()) {
            Set<String> planned = plan.getItems().stream().map(PortfolioItem::getSymbol).collect(Collectors.toSet());
            Set<String> given = held.stream().map(PortfolioItem::getSymbol).collect(Collectors.toCollection(HashSet::new));
            if (!planned.equals(given)) {
                errors.add(new FieldError("holdings", "투자 계획의 모든 종목과 같은 종목의 수량·평균 매입 가격을 입력해 주세요."));
            }
        }
        if (!errors.isEmpty()) {
            throw PortfolioInputValidator.invalid(errors);
        }
        if (portfolios.countByUserId(principal.id()) >= MAX_PORTFOLIOS) {
            throw new BusinessException(ErrorCode.PORTFOLIO_LIMIT_EXCEEDED);
        }
        requireFreeName(principal, name, null);
        Instant now = clock.instant();
        Portfolio actual = portfolios.saveAndFlush(
            new Portfolio(principal.id(), PortfolioKind.ACTUAL, name, held, now));
        plan.convertedTo(actual.getId(), now);
        history.record(actual.getId(), ChangeReason.CONVERTED, "투자 계획 '" + plan.getName() + "'에서 전환", name, held,
            null, now);
        return PortfolioResponse.from(actual);
    }

    /** The actual portfolios of the user in a stable order, for the performance and comparison of holdings. */
    @Transactional(readOnly = true)
    public List<Portfolio> actualPortfolios(AuthenticatedUser principal) {
        accounts.require(principal);
        return portfolios.findAllWithItems(principal.id(), PortfolioKind.ACTUAL);
    }

    private Portfolio find(AuthenticatedUser principal, UUID id) {
        return portfolios.findByIdAndUserId(id, principal.id())
            .orElseThrow(() -> new BusinessException(ErrorCode.PORTFOLIO_NOT_FOUND));
    }

    private void requireFreeName(AuthenticatedUser principal, String name, UUID excluded) {
        boolean taken = excluded == null
            ? portfolios.existsByUserIdAndNameIgnoreCase(principal.id(), name)
            : portfolios.existsByUserIdAndNameIgnoreCaseAndIdNot(principal.id(), name, excluded);
        if (taken) {
            throw new BusinessException(ErrorCode.PORTFOLIO_NAME_TAKEN,
                List.of(new FieldError("name", "같은 이름의 포트폴리오가 이미 있습니다.")));
        }
    }

    private static PortfolioKind kind(String value, List<FieldError> errors) {
        try {
            return PortfolioKind.valueOf(value == null ? "" : value);
        } catch (IllegalArgumentException unknown) {
            errors.add(new FieldError("kind", "종류는 PLAN 또는 ACTUAL이어야 합니다."));
            return null;
        }
    }

    private static String defaultName(String planName) {
        int room = PortfolioInputValidator.MAX_NAME_LENGTH - CONVERTED_SUFFIX.length();
        String base = planName.codePointCount(0, planName.length()) <= room ? planName
            : planName.substring(0, planName.offsetByCodePoints(0, room)).strip();
        return base + CONVERTED_SUFFIX;
    }
}
