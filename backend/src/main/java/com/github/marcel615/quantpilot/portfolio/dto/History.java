package com.github.marcel615.quantpilot.portfolio.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.github.marcel615.quantpilot.portfolio.dto.response.PortfolioResponse;
import com.github.marcel615.quantpilot.portfolio.entity.ChangeReason;
import com.github.marcel615.quantpilot.portfolio.entity.ReanalysisStatus;

/** The saved states of a portfolio, newest first, next to the state it has now. */
public final class History {
    private History() {}

    /** A symbol that differs between a revision and the one before it; a missing side means it was not held. */
    public record Change(String symbol, PortfolioResponse.Item before, PortfolioResponse.Item after) {}

    public record Revision(
        int number,
        ChangeReason reason,
        String memo,
        String name,
        String previousName,
        Instant createdAt,
        UUID reanalysisId,
        boolean current,
        boolean first,
        List<PortfolioResponse.Item> items,
        List<Change> changes
    ) {}

    public record ReanalysisEntry(
        UUID id,
        ReanalysisStatus status,
        LocalDate periodStart,
        LocalDate periodEnd,
        String chosenProfile,
        Instant createdAt,
        Instant decidedAt
    ) {}

    /** {@code reanalyses} is only on the first page; {@code nextBefore} is null on the last page. */
    public record Page(
        PortfolioResponse portfolio,
        List<Revision> revisions,
        List<ReanalysisEntry> reanalyses,
        Integer nextBefore
    ) {}
}
