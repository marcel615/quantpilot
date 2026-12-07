CREATE TABLE quantpilot.users (
    id uuid PRIMARY KEY,
    email varchar(254) NOT NULL,
    nickname varchar(20) NOT NULL,
    password_hash varchar(60) NOT NULL,
    created_at timestamptz NOT NULL,
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT ck_users_email_normalized CHECK (email = lower(btrim(email)))
);

-- One row per issued verification code. The newest row of an email is the active one; older rows only count
-- toward the hourly send limit until they are purged.
CREATE TABLE quantpilot.signup_verifications (
    id uuid PRIMARY KEY,
    email varchar(254) NOT NULL,
    code_hash varchar(60) NOT NULL,
    code_expires_at timestamptz NOT NULL,
    failed_attempts integer NOT NULL DEFAULT 0,
    token_hash varchar(64),
    token_expires_at timestamptz,
    consumed_at timestamptz,
    created_at timestamptz NOT NULL,
    CONSTRAINT ck_signup_verifications_email_normalized CHECK (email = lower(btrim(email)))
);

CREATE INDEX ix_signup_verifications_email_created_at
    ON quantpilot.signup_verifications (email, created_at DESC);

CREATE UNIQUE INDEX uq_signup_verifications_token_hash
    ON quantpilot.signup_verifications (token_hash)
    WHERE token_hash IS NOT NULL;
