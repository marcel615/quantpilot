package com.github.marcel615.quantpilot.analysis.service;

import java.util.ArrayList;
import java.util.List;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.client.ConditionsOutcome;
import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.ConfirmedConditions;
import com.github.marcel615.quantpilot.analysis.exception.InvalidConditionsException;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AnalysisConditionsService {
    private final SupportedSymbols supported;
    private final AnalyticsClient analytics;

    public ConfirmedConditions confirm(ConditionsRequest request) {
        List<FieldError> errors = new ArrayList<>(supported.unsupported(request.symbols()));
        ConditionsOutcome outcome = analytics.confirm(request);
        if (outcome.rejection() != null) {
            errors.addAll(outcome.rejection().errors());
        }
        if (!errors.isEmpty()) {
            throw new InvalidConditionsException(errors);
        }
        ConfirmedConditions confirmed = outcome.confirmed();
        if (confirmed == null || !confirmed.isComplete(request.symbols())) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_CONDITIONS);
        }
        return confirmed;
    }
}
