-- Personal data of QP-28. Every table belongs to a user and is removed with the account (QP-35 deletes users rows).

CREATE TABLE quantpilot.watchlist_items (
    user_id uuid NOT NULL REFERENCES quantpilot.users (id) ON DELETE CASCADE,
    symbol varchar(20) NOT NULL,
    created_at timestamptz NOT NULL,
    CONSTRAINT pk_watchlist_items PRIMARY KEY (user_id, symbol)
);

CREATE INDEX ix_watchlist_items_user_created_at
    ON quantpilot.watchlist_items (user_id, created_at DESC, symbol);

-- A named investment plan (PLAN: virtual symbols and target weights) or a real holding set (ACTUAL: quantity and cost).
CREATE TABLE quantpilot.portfolios (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES quantpilot.users (id) ON DELETE CASCADE,
    kind varchar(10) NOT NULL,
    name varchar(40) NOT NULL,
    -- The ACTUAL portfolio a plan was converted into; empty again when that portfolio is deleted.
    converted_portfolio_id uuid REFERENCES quantpilot.portfolios (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ck_portfolios_kind CHECK (kind IN ('PLAN', 'ACTUAL')),
    CONSTRAINT ck_portfolios_name CHECK (name = btrim(name) AND char_length(name) >= 1),
    CONSTRAINT ck_portfolios_converted CHECK (kind = 'PLAN' OR converted_portfolio_id IS NULL)
);

CREATE UNIQUE INDEX uq_portfolios_user_name ON quantpilot.portfolios (user_id, lower(name));

CREATE UNIQUE INDEX uq_portfolios_converted_portfolio
    ON quantpilot.portfolios (converted_portfolio_id)
    WHERE converted_portfolio_id IS NOT NULL;

CREATE INDEX ix_portfolios_user_created_at ON quantpilot.portfolios (user_id, created_at, id);

CREATE TABLE quantpilot.portfolio_items (
    portfolio_id uuid NOT NULL REFERENCES quantpilot.portfolios (id) ON DELETE CASCADE,
    item_order integer NOT NULL,
    symbol varchar(20) NOT NULL,
    target_weight_percent numeric(5, 2),
    quantity numeric(20, 8),
    average_price numeric(18, 4),
    CONSTRAINT pk_portfolio_items PRIMARY KEY (portfolio_id, item_order),
    -- Deferred so a replaced list can move a symbol to another position inside one transaction.
    CONSTRAINT uq_portfolio_items_symbol UNIQUE (portfolio_id, symbol) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT ck_portfolio_items_shape CHECK (
        (target_weight_percent IS NOT NULL AND quantity IS NULL AND average_price IS NULL
            AND target_weight_percent > 0 AND target_weight_percent <= 100)
        OR (target_weight_percent IS NULL AND quantity > 0 AND average_price > 0)
    )
);
