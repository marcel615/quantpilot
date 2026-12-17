package com.github.marcel615.quantpilot.portfolio.entity;

/** A reanalysis waits for the user's decision; only an approval changes the plan. */
public enum ReanalysisStatus {
    PENDING,
    APPROVED,
    REJECTED
}
