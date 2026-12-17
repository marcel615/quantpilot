package com.github.marcel615.quantpilot.portfolio.entity;

/** Why a portfolio got a new revision; the first revision of a portfolio older than the history is BASELINE. */
public enum ChangeReason {
    BASELINE,
    CREATED,
    CONVERTED,
    EDITED,
    TRADE,
    REBALANCING,
    CORRECTION,
    REANALYSIS
}
