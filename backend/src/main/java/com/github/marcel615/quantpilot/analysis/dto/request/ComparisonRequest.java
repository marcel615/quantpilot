package com.github.marcel615.quantpilot.analysis.dto.request;

import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.AnalysisPeriod;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisWeights;

/** The confirmed analysis conditions plus the portfolios to compare with them. */
public record ComparisonRequest(
    List<String> symbols,
    AnalysisPeriod period,
    String riskTarget,
    AnalysisWeights weights,
    List<ComparisonScenarioRequest> scenarios
) {}
