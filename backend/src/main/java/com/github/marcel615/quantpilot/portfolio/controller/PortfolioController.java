package com.github.marcel615.quantpilot.portfolio.controller;

import java.net.URI;
import java.util.UUID;

import com.github.marcel615.quantpilot.analysis.dto.response.HoldingsPerformanceResponse;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.request.ConversionRequest;
import com.github.marcel615.quantpilot.portfolio.dto.request.InclusionComparisonRequest;
import com.github.marcel615.quantpilot.portfolio.dto.request.PortfolioRequest;
import com.github.marcel615.quantpilot.portfolio.dto.request.PortfolioUpdateRequest;
import com.github.marcel615.quantpilot.portfolio.dto.response.InclusionComparisonResponse;
import com.github.marcel615.quantpilot.portfolio.dto.response.PortfolioListResponse;
import com.github.marcel615.quantpilot.portfolio.dto.response.PortfolioResponse;
import com.github.marcel615.quantpilot.portfolio.service.InclusionComparisonService;
import com.github.marcel615.quantpilot.portfolio.service.PortfolioPerformanceService;
import com.github.marcel615.quantpilot.portfolio.service.PortfolioService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Investment plans and actual holdings of the user of the session. */
@RestController
@Profile("postgres")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@RequiredArgsConstructor
@RequestMapping("/api/portfolios")
public class PortfolioController {
    private final PortfolioService portfolios;
    private final PortfolioPerformanceService performance;
    private final InclusionComparisonService inclusion;

    @GetMapping
    public PortfolioListResponse list(@AuthenticationPrincipal AuthenticatedUser user) {
        return new PortfolioListResponse(portfolios.list(user));
    }

    @PostMapping
    public ResponseEntity<PortfolioResponse> create(
        @AuthenticationPrincipal AuthenticatedUser user,
        @RequestBody PortfolioRequest request
    ) {
        PortfolioResponse created = portfolios.create(user, request);
        return ResponseEntity.created(URI.create("/api/portfolios/" + created.id())).body(created);
    }

    /** Value and concentration of the actual holdings, per portfolio and consolidated by symbol. */
    @GetMapping("/performance")
    public HoldingsPerformanceResponse performance(@AuthenticationPrincipal AuthenticatedUser user) {
        return performance.performance(user);
    }

    /** Whole-account performance before and after adding new candidates to the actual holdings. */
    @PostMapping("/inclusion-comparison")
    public InclusionComparisonResponse compare(
        @AuthenticationPrincipal AuthenticatedUser user,
        @RequestBody InclusionComparisonRequest request
    ) {
        return inclusion.compare(user, request);
    }

    @GetMapping("/{id}")
    public PortfolioResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return portfolios.get(user, id);
    }

    @PutMapping("/{id}")
    public PortfolioResponse update(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id,
        @RequestBody PortfolioUpdateRequest request
    ) {
        return portfolios.update(user, id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        portfolios.delete(user, id);
        return ResponseEntity.noContent().build();
    }

    /** Turns a plan into a new actual portfolio with the real quantities and average prices. */
    @PostMapping("/{id}/conversion")
    public ResponseEntity<PortfolioResponse> convert(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id,
        @RequestBody ConversionRequest request
    ) {
        PortfolioResponse created = portfolios.convert(user, id, request);
        return ResponseEntity.created(URI.create("/api/portfolios/" + created.id())).body(created);
    }
}
