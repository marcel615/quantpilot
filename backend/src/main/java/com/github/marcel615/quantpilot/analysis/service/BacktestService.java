package com.github.marcel615.quantpilot.analysis.service;

import java.util.ArrayList;
import java.util.List;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.dto.Allocation;
import com.github.marcel615.quantpilot.analysis.dto.request.BacktestRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.BacktestResponse;
import com.github.marcel615.quantpilot.analysis.exception.InvalidConditionsException;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class BacktestService {
    private final SupportedSymbols supported;
    private final AnalyticsClient analytics;

    public BacktestResponse run(BacktestRequest request) {
        List<FieldError> errors = new ArrayList<>();
        for (int index = 0; index < request.strategies().size(); index++) {
            List<String> symbols = request.strategies().get(index).allocations().stream()
                .map(Allocation::symbol).toList();
            errors.addAll(supported.unsupported("strategies[" + index + "].allocations", symbols));
        }
        if (!errors.isEmpty()) {
            throw new InvalidConditionsException(errors);
        }
        BacktestResponse result = analytics.backtest(request);
        if (result == null || !result.isComplete(request)) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT);
        }
        return result;
    }
}
