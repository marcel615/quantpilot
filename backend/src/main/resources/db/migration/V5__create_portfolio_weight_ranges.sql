CREATE TABLE quantpilot.portfolio_weight_ranges (
    actual_id uuid NOT NULL REFERENCES quantpilot.portfolios (id) ON DELETE CASCADE,
    plan_id uuid NOT NULL REFERENCES quantpilot.portfolios (id) ON DELETE CASCADE,
    symbol varchar(20) NOT NULL,
    tolerance numeric(5, 2) NOT NULL CHECK (tolerance BETWEEN 0 AND 100),
    PRIMARY KEY (actual_id, plan_id, symbol),
    CHECK (actual_id <> plan_id)
);

CREATE INDEX ix_portfolio_weight_ranges_plan ON quantpilot.portfolio_weight_ranges (plan_id);
