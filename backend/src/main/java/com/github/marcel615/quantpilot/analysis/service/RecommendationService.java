package com.github.marcel615.quantpilot.analysis.service;

import java.util.List;

import com.github.marcel615.quantpilot.analysis.client.AnalyticsClient;
import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.RecommendationResponse;
import com.github.marcel615.quantpilot.analysis.exception.InvalidConditionsException;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RecommendationService {
    private final SupportedSymbols supported;
    private final AnalyticsClient analytics;

    public RecommendationResponse recommend(ConditionsRequest request) {
        List<FieldError> errors = supported.unsupported(request.symbols());
        if (!errors.isEmpty()) {
            throw new InvalidConditionsException(errors);
        }
        RecommendationResponse result = analytics.recommend(request);
        if (result == null || !result.isComplete(request.symbols())) {
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT);
        }
        return result;
    }
}
