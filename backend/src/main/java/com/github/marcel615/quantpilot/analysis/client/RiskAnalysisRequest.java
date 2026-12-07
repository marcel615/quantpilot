package com.github.marcel615.quantpilot.analysis.client;

import java.util.List;
import java.util.Map;

import com.github.marcel615.quantpilot.analysis.dto.AnalysisPeriod;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisWeights;
import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;

/** What Analytics receives for a risk analysis: the entered conditions plus the sector of each symbol. */
public record RiskAnalysisRequest(
    List<String> symbols,
    AnalysisPeriod period,
    String riskTarget,
    AnalysisWeights weights,
    Map<String, String> sectors
) {
    public static RiskAnalysisRequest of(ConditionsRequest request, Map<String, String> sectors) {
        return new RiskAnalysisRequest(request.symbols(), request.period(), request.riskTarget(), request.weights(),
            sectors);
    }
}
