-- Rate limits (B0-08): one counter per policy, subject and fixed time window.
-- A request is admitted by a single INSERT ... ON CONFLICT DO UPDATE on this table, so two requests can never
-- both take the last free place, on one instance or on several. Rules: docs/development/tasks/B0-08.md.

CREATE TABLE rate_limit_counter (
    -- A name chosen by the code, for example 'auth-login-ip'. Never taken from the request.
    policy       varchar(64)  NOT NULL,
    -- HMAC-SHA256 of the subject (client address, normalized e-mail) with a secret kept outside the database.
    -- The e-mail or address itself is never stored: a plain hash of an e-mail or phone is reversed by guessing.
    subject      bytea        NOT NULL,
    -- Start of the fixed window; every instance computes it from the clock of the database.
    window_start timestamptz  NOT NULL,
    -- Requests admitted in this window, plus one once the limit is reached (the counter stops there).
    hits         integer      NOT NULL,
    -- End of the window. After it the row means nothing and the cleanup may delete it.
    expires_at   timestamptz  NOT NULL,
    CONSTRAINT pk_rate_limit_counter PRIMARY KEY (policy, subject, window_start),
    CONSTRAINT ck_rate_limit_counter_policy CHECK (policy ~ '^[a-z][a-z0-9]*(-[a-z0-9]+)*$'),
    CONSTRAINT ck_rate_limit_counter_subject CHECK (octet_length(subject) = 32),
    CONSTRAINT ck_rate_limit_counter_hits CHECK (hits >= 1),
    CONSTRAINT ck_rate_limit_counter_window CHECK (expires_at > window_start)
);

-- The cleanup deletes ended windows in batches.
CREATE INDEX ix_rate_limit_counter_expires_at ON rate_limit_counter (expires_at);
