package com.github.marcel615.quantpilot.analysis.dto.request;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.github.marcel615.quantpilot.analysis.dto.Allocation;

/** One portfolio to compare; only the field that matches its type is used. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ComparisonScenarioRequest(
    String name,
    String type,
    BigDecimal cashPercent,
    List<Allocation> candidates,
    List<Allocation> allocations
) {}
