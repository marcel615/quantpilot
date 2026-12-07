package com.github.marcel615.quantpilot.analysis.client;

import com.github.marcel615.quantpilot.analysis.dto.response.ConditionErrors;
import com.github.marcel615.quantpilot.analysis.dto.response.ConfirmedConditions;

/** What the analytics service answered to a conditions request: confirmed conditions or a rejection. */
public record ConditionsOutcome(
    ConfirmedConditions confirmed,
    ConditionErrors rejection
) {}
