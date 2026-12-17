package com.github.marcel615.quantpilot.portfolio.controller;

import java.net.URI;
import java.util.UUID;

import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.FollowUp;
import com.github.marcel615.quantpilot.portfolio.dto.History;
import com.github.marcel615.quantpilot.portfolio.dto.Reanalysis;
import com.github.marcel615.quantpilot.portfolio.service.FollowUpService;
import com.github.marcel615.quantpilot.portfolio.service.PortfolioHistoryService;
import com.github.marcel615.quantpilot.portfolio.service.ReanalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Change history, reanalysis and follow-up performance of the portfolios of the user of the session. */
@RestController
@Profile("postgres")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@RequiredArgsConstructor
@RequestMapping("/api/portfolios/{id}")
public class PortfolioHistoryController {
    private final PortfolioHistoryService history;
    private final ReanalysisService reanalyses;
    private final FollowUpService followUp;

    @GetMapping("/history")
    public History.Page history(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id,
        @RequestParam(required = false) Integer before,
        @RequestParam(required = false) Integer limit
    ) {
        return history.history(user, id, before, limit);
    }

    /** The saved composition before a revision, kept, against the revision's composition from the change on. */
    @GetMapping("/revisions/{number}/follow-up")
    public FollowUp.Result followUp(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id,
        @PathVariable int number
    ) {
        return followUp.compare(user, id, number);
    }

    @PostMapping("/reanalyses")
    public ResponseEntity<Reanalysis.Detail> analyze(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id,
        @RequestBody Reanalysis.Request request
    ) {
        Reanalysis.Detail created = reanalyses.analyze(user, id, request);
        return ResponseEntity.created(URI.create("/api/portfolios/" + id + "/reanalyses/" + created.id()))
            .body(created);
    }

    @GetMapping("/reanalyses/pending")
    public Reanalysis.Pending pending(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return reanalyses.pending(user, id);
    }

    @GetMapping("/reanalyses/{reanalysisId}")
    public Reanalysis.Detail reanalysis(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id,
        @PathVariable UUID reanalysisId
    ) {
        return reanalyses.get(user, id, reanalysisId);
    }

    @PostMapping("/reanalyses/{reanalysisId}/decision")
    public Reanalysis.Outcome decide(
        @AuthenticationPrincipal AuthenticatedUser user,
        @PathVariable UUID id,
        @PathVariable UUID reanalysisId,
        @RequestBody Reanalysis.Decision decision
    ) {
        return reanalyses.decide(user, id, reanalysisId, decision);
    }
}
