package com.github.marcel615.quantpilot.analysis.dto.response;

import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.AnalysisPeriod;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisWeights;

public record ConfirmedConditions(
    List<String> symbols,
    AnalysisPeriod period,
    String riskTarget,
    AnalysisWeights weights
) {
    public boolean isComplete(List<String> requested) {
        return symbols != null && symbols.equals(requested) && period != null && riskTarget != null
            && weights != null && weights.mode() != null && weights.allocations() != null
            && weights.allocations().size() == symbols.size()
            && weights.allocations().stream().allMatch(item -> item != null && item.weightPercent() != null);
    }
}
