-- Change history and reanalysis of portfolios (QP-47). Every table belongs to a portfolio of a user and is removed
-- with it (QP-35 deletes the users row, which deletes the portfolios, which delete these rows).

-- Each analysis a plan went through; the saved result is what the user saw when deciding.
CREATE TABLE quantpilot.portfolio_reanalyses (
    id uuid PRIMARY KEY,
    portfolio_id uuid NOT NULL REFERENCES quantpilot.portfolios (id) ON DELETE CASCADE,
    -- The revision of the plan that was analyzed; an approval is refused once the plan has moved past it.
    base_revision_no integer NOT NULL CHECK (base_revision_no >= 1),
    status varchar(10) NOT NULL,
    period_start date NOT NULL,
    period_end date NOT NULL,
    chosen_profile varchar(10),
    result text NOT NULL,
    created_at timestamptz NOT NULL,
    decided_at timestamptz,
    CONSTRAINT ck_portfolio_reanalyses_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT ck_portfolio_reanalyses_profile CHECK (
        chosen_profile IS NULL OR chosen_profile IN ('RETURN', 'BALANCED', 'STABILITY')),
    CONSTRAINT ck_portfolio_reanalyses_decision CHECK (
        (status = 'PENDING' AND decided_at IS NULL AND chosen_profile IS NULL)
        OR (status = 'APPROVED' AND decided_at IS NOT NULL AND chosen_profile IS NOT NULL)
        OR (status = 'REJECTED' AND decided_at IS NOT NULL AND chosen_profile IS NULL))
);

-- A plan has at most one undecided analysis; running it again replaces that one.
CREATE UNIQUE INDEX uq_portfolio_reanalyses_pending
    ON quantpilot.portfolio_reanalyses (portfolio_id) WHERE status = 'PENDING';

CREATE INDEX ix_portfolio_reanalyses_portfolio_decided
    ON quantpilot.portfolio_reanalyses (portfolio_id, decided_at DESC, id);

-- One row per saved state of a portfolio: its name and items as they were after the change.
CREATE TABLE quantpilot.portfolio_revisions (
    id uuid PRIMARY KEY,
    portfolio_id uuid NOT NULL REFERENCES quantpilot.portfolios (id) ON DELETE CASCADE,
    revision_no integer NOT NULL CHECK (revision_no >= 1),
    reason varchar(12) NOT NULL,
    memo varchar(100),
    name varchar(40) NOT NULL,
    reanalysis_id uuid REFERENCES quantpilot.portfolio_reanalyses (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL,
    CONSTRAINT uq_portfolio_revisions_number UNIQUE (portfolio_id, revision_no),
    CONSTRAINT ck_portfolio_revisions_reason CHECK (reason IN (
        'BASELINE', 'CREATED', 'CONVERTED', 'EDITED', 'TRADE', 'REBALANCING', 'CORRECTION', 'REANALYSIS')),
    CONSTRAINT ck_portfolio_revisions_memo CHECK (memo IS NULL OR (memo = btrim(memo) AND char_length(memo) >= 1))
);

CREATE INDEX ix_portfolio_revisions_reanalysis ON quantpilot.portfolio_revisions (reanalysis_id)
    WHERE reanalysis_id IS NOT NULL;

CREATE TABLE quantpilot.portfolio_revision_items (
    revision_id uuid NOT NULL REFERENCES quantpilot.portfolio_revisions (id) ON DELETE CASCADE,
    item_order integer NOT NULL,
    symbol varchar(20) NOT NULL,
    target_weight_percent numeric(5, 2),
    quantity numeric(20, 8),
    average_price numeric(18, 4),
    CONSTRAINT pk_portfolio_revision_items PRIMARY KEY (revision_id, item_order),
    CONSTRAINT uq_portfolio_revision_items_symbol UNIQUE (revision_id, symbol),
    CONSTRAINT ck_portfolio_revision_items_shape CHECK (
        (target_weight_percent IS NOT NULL AND quantity IS NULL AND average_price IS NULL
            AND target_weight_percent > 0 AND target_weight_percent <= 100)
        OR (target_weight_percent IS NULL AND quantity > 0 AND average_price > 0)
    )
);

-- Portfolios saved before this migration start their history with the state they have now.
INSERT INTO quantpilot.portfolio_revisions (id, portfolio_id, revision_no, reason, name, created_at)
SELECT gen_random_uuid(), p.id, 1, 'BASELINE', p.name, p.updated_at
  FROM quantpilot.portfolios p;

INSERT INTO quantpilot.portfolio_revision_items
    (revision_id, item_order, symbol, target_weight_percent, quantity, average_price)
SELECT r.id, i.item_order, i.symbol, i.target_weight_percent, i.quantity, i.average_price
  FROM quantpilot.portfolio_revisions r
  JOIN quantpilot.portfolio_items i ON i.portfolio_id = r.portfolio_id;
