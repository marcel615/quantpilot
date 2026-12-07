package com.github.marcel615.quantpilot.analysis.dto.response;

public record AnalysisDemoResponse(
    Double cumulativeReturn,
    Double maximumDrawdown
) {}
