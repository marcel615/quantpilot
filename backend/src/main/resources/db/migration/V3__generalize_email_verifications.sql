-- The verification codes of QP-32 now also authorize password resets, so each row records what it is for.
-- A signup code and a reset code of one email never affect each other.
ALTER TABLE quantpilot.signup_verifications RENAME TO email_verifications;
ALTER TABLE quantpilot.email_verifications
    RENAME CONSTRAINT ck_signup_verifications_email_normalized TO ck_email_verifications_email_normalized;
ALTER INDEX quantpilot.signup_verifications_pkey RENAME TO email_verifications_pkey;
ALTER INDEX quantpilot.uq_signup_verifications_token_hash RENAME TO uq_email_verifications_token_hash;
DROP INDEX quantpilot.ix_signup_verifications_email_created_at;

ALTER TABLE quantpilot.email_verifications ADD COLUMN purpose varchar(20) NOT NULL DEFAULT 'SIGNUP';
ALTER TABLE quantpilot.email_verifications ALTER COLUMN purpose DROP DEFAULT;
ALTER TABLE quantpilot.email_verifications
    ADD CONSTRAINT ck_email_verifications_purpose CHECK (purpose IN ('SIGNUP', 'PASSWORD_RESET'));

CREATE INDEX ix_email_verifications_email_purpose_created_at
    ON quantpilot.email_verifications (email, purpose, created_at DESC);
