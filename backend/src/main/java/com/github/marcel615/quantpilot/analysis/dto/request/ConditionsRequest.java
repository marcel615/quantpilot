package com.github.marcel615.quantpilot.analysis.dto.request;

import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.AnalysisPeriod;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisWeights;

public record ConditionsRequest(
    List<String> symbols,
    AnalysisPeriod period,
    String riskTarget,
    AnalysisWeights weights
) {}
