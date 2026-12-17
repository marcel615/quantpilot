package com.github.marcel615.quantpilot.analysis.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.marcel615.quantpilot.analysis.dto.request.BacktestRequest;
import com.github.marcel615.quantpilot.analysis.dto.request.ComparisonRequest;
import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.request.HoldingsValuationRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.AnalysisDemoResponse;
import com.github.marcel615.quantpilot.analysis.dto.response.BacktestResponse;
import com.github.marcel615.quantpilot.analysis.dto.response.ConditionErrors;
import com.github.marcel615.quantpilot.analysis.dto.response.ConfirmedConditions;
import com.github.marcel615.quantpilot.analysis.dto.response.HoldingsPerformanceResponse;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioComparisonResponse;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioRiskResponse;
import com.github.marcel615.quantpilot.analysis.dto.response.RecommendationResponse;
import com.github.marcel615.quantpilot.analysis.exception.InvalidConditionsException;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.portfolio.dto.FollowUp;
import com.github.marcel615.quantpilot.portfolio.dto.Rebalancing;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** HTTP client for the Python analytics service: short timeouts, except for the price-fetching analyses. */
@Component
public class AnalyticsClient {
    private final RestClient client;
    private final RestClient riskClient;
    private final ObjectMapper json;

    public AnalyticsClient(RestClient.Builder builder, ObjectMapper json,
        @Value("${quantpilot.analysis-demo-url}") String analyticsUrl,
        @Value("${quantpilot.analysis-risk-timeout}") Duration riskTimeout) {
        this.json = json;
        client = create(builder, analyticsUrl, Duration.ofSeconds(3));
        riskClient = create(builder, analyticsUrl, riskTimeout);
    }

    private static RestClient create(RestClient.Builder builder, String analyticsUrl, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        return builder.clone().baseUrl(analyticsUrl).requestFactory(requestFactory).build();
    }

    public AnalysisDemoResponse analyzeDemo() {
        try {
            AnalysisDemoResponse result = client.get().uri("/analysis-demo").retrieve().body(AnalysisDemoResponse.class);
            if (result != null && result.cumulativeReturn() != null && result.maximumDrawdown() != null) {
                return result;
            }
            throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT);
        } catch (RestClientException exception) {
            throw new BusinessException(ErrorCode.ANALYTICS_UNAVAILABLE, exception);
        }
    }

    public ConditionsOutcome confirm(ConditionsRequest request) {
        try {
            // Send a sized body: the Python server does not read chunked requests.
            byte[] body = json.writeValueAsBytes(request);
            return client.post().uri("/portfolio-conditions").contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((clientRequest, response) -> {
                    if (response.getStatusCode().value() == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
                        ConditionErrors rejection = response.bodyTo(ConditionErrors.class);
                        if (rejection == null || rejection.errors() == null || rejection.errors().isEmpty()) {
                            throw new BusinessException(ErrorCode.UNREADABLE_ANALYTICS_REJECTION);
                        }
                        return new ConditionsOutcome(null, rejection);
                    }
                    if (response.getStatusCode().is2xxSuccessful()) {
                        return new ConditionsOutcome(response.bodyTo(ConfirmedConditions.class), null);
                    }
                    throw new BusinessException(ErrorCode.ANALYTICS_UNAVAILABLE);
                });
        } catch (RestClientException | JsonProcessingException exception) {
            // Analysis conditions already expose unreadable upstream JSON as a body error.
            if (exception.getCause() instanceof HttpMessageNotReadableException unreadable) {
                throw unreadable;
            }
            throw new BusinessException(ErrorCode.ANALYTICS_UNAVAILABLE, exception);
        }
    }

    /** Fetches prices and calculates the risk metrics; a rejection or data shortage becomes the matching error. */
    public PortfolioRiskResponse analyzeRisk(RiskAnalysisRequest request) {
        return postPriced("/portfolio-risk", request, PortfolioRiskResponse.class);
    }

    /** Fetches prices and compares the portfolios; a rejection or data shortage becomes the matching error. */
    public PortfolioComparisonResponse compare(ComparisonRequest request) {
        return postPriced("/portfolio-comparison", request, PortfolioComparisonResponse.class);
    }

    public BacktestResponse backtest(BacktestRequest request) {
        return postPriced("/portfolio-backtest", request, BacktestResponse.class);
    }

    /** Values the holdings at the latest completed close of each symbol; symbols without a price stay unpriced. */
    public HoldingsPerformanceResponse valueHoldings(HoldingsValuationRequest request) {
        return postPriced("/holdings-valuation", request, HoldingsPerformanceResponse.class);
    }

    public Rebalancing.Report rebalance(Rebalancing.Calculation request) {
        return postPriced("/portfolio-rebalancing", request, Rebalancing.Report.class);
    }

    /** Compares a composition with the one it replaced from the change onward, on prices known at the change. */
    public FollowUp.Report followUp(FollowUp.Calculation request) {
        return postPriced("/portfolio-followup", request, FollowUp.Report.class);
    }

    public RecommendationResponse recommend(ConditionsRequest request) {
        return postPriced("/portfolio-recommendations", request, RecommendationResponse.class);
    }

    private <T> T postPriced(String path, Object request, Class<T> type) {
        try {
            byte[] body = json.writeValueAsBytes(request);
            return riskClient.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange((clientRequest, response) -> {
                    int status = response.getStatusCode().value();
                    if (response.getStatusCode().is2xxSuccessful()) {
                        return response.bodyTo(type);
                    }
                    if (status == HttpStatus.UNPROCESSABLE_ENTITY.value()) {
                        throw new InvalidConditionsException(rejectedFields(response));
                    }
                    if (status == HttpStatus.CONFLICT.value()) {
                        throw new BusinessException(ErrorCode.INSUFFICIENT_ANALYSIS_DATA, rejectedFields(response));
                    }
                    if (status == HttpStatus.SERVICE_UNAVAILABLE.value()) {
                        throw new BusinessException(ErrorCode.MARKET_DATA_UNAVAILABLE);
                    }
                    throw new BusinessException(ErrorCode.ANALYTICS_UNAVAILABLE);
                });
        } catch (RestClientException | JsonProcessingException exception) {
            if (exception.getCause() instanceof HttpMessageNotReadableException) {
                throw new BusinessException(ErrorCode.INCOMPLETE_ANALYSIS_RESULT, exception);
            }
            throw new BusinessException(ErrorCode.ANALYTICS_UNAVAILABLE, exception);
        }
    }

    private static List<FieldError> rejectedFields(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
        ConditionErrors rejection;
        try {
            rejection = response.bodyTo(ConditionErrors.class);
        } catch (RestClientException unreadable) {
            throw new BusinessException(ErrorCode.UNREADABLE_ANALYTICS_REJECTION, unreadable);
        }
        if (rejection == null || rejection.errors() == null || rejection.errors().isEmpty()) {
            throw new BusinessException(ErrorCode.UNREADABLE_ANALYTICS_REJECTION);
        }
        return rejection.errors();
    }
}
