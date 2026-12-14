package com.github.marcel615.quantpilot.portfolio.dto.request;

import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.Allocation;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisPeriod;

public record InclusionComparisonRequest(
    AnalysisPeriod period,
    List<Allocation> candidates
) {}
