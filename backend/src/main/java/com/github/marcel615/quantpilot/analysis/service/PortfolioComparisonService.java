package com.github.marcel615.quantpilot.analysis.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.dto.Allocation;
import com.github.marcel615.quantpilot.analysis.dto.request.ComparisonRequest;
import com.github.marcel615.quantpilot.analysis.dto.request.ComparisonScenarioRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioComparisonResponse;
import com.github.marcel615.quantpilot.analysis.exception.InvalidConditionsException;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PortfolioComparisonService {
    private final SupportedSymbols supported;
    private final AnalyticsClient analytics;

    public PortfolioComparisonResponse compare(ComparisonRequest request) {
        List<FieldError> unsupported = unsupported(request);
        if (!unsupported.isEmpty()) {
            throw new InvalidConditionsException(unsupported);
        }
        PortfolioComparisonResponse result = analytics.compare(request);
        if (result == null || !result.isComplete(request.symbols(), request.scenarios())) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT);
        }
        return result;
    }

    /** Unsupported symbols of the base portfolio and of every scenario, each under the field that holds them. */
    private List<FieldError> unsupported(ComparisonRequest request) {
        List<FieldError> errors = new ArrayList<>(supported.unsupported(request.symbols()));
        List<ComparisonScenarioRequest> scenarios = request.scenarios();
        for (int index = 0; scenarios != null && index < scenarios.size(); index++) {
            ComparisonScenarioRequest scenario = scenarios.get(index);
            if (scenario != null) {
                String prefix = "scenarios[" + index + "].";
                errors.addAll(supported.unsupported(prefix + "candidates", symbols(scenario.candidates())));
                errors.addAll(supported.unsupported(prefix + "allocations", symbols(scenario.allocations())));
            }
        }
        return errors;
    }

    private static List<String> symbols(List<Allocation> allocations) {
        return allocations == null ? null
            : allocations.stream().filter(Objects::nonNull).map(Allocation::symbol).toList();
    }
}
