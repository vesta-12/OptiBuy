-- Idempotency (B0-07): the saved result of an operation that must not run twice.
-- A row is inserted by the transaction of the operation itself and commits or rolls back with it,
-- so a committed row always belongs to a committed operation. Rules: docs/development/tasks/B0-07.md.

CREATE TABLE idempotency_key (
    id                  uuid         NOT NULL,
    -- No foreign key to user_account: this table belongs to the shared kernel, which must not depend
    -- on identity. A row lives only until expires_at, and user ids are never reused.
    user_id             uuid         NOT NULL,
    -- A stable name chosen by the code, for example 'procurement.checkout'. Not taken from the request.
    operation           varchar(100) NOT NULL,
    idempotency_key     uuid         NOT NULL,
    -- SHA-256 of the method, path, query and body of the request (B0-07.md, "Отпечаток").
    request_fingerprint bytea        NOT NULL,
    -- NULL only inside the transaction that claimed the key; see the trigger below.
    response_status     smallint,
    response_location   varchar(2048),
    -- The exact JSON sent to the client, NULL for a response without a body.
    response_body       text,
    created_at          timestamptz  NOT NULL,
    expires_at          timestamptz  NOT NULL,
    CONSTRAINT pk_idempotency_key PRIMARY KEY (id),
    -- The scope of a key (G-11): one user, one operation. Other users and operations may use the same text.
    CONSTRAINT uq_idempotency_key_scope UNIQUE (user_id, operation, idempotency_key),
    CONSTRAINT ck_idempotency_key_operation CHECK (operation ~ '^[a-z][a-z0-9]*(\.[a-z][a-z0-9-]*)+$'),
    CONSTRAINT ck_idempotency_key_fingerprint CHECK (octet_length(request_fingerprint) = 32),
    -- Only a success is saved. A failure rolls the row back together with the operation.
    CONSTRAINT ck_idempotency_key_status CHECK (response_status IS NULL OR response_status BETWEEN 200 AND 299),
    CONSTRAINT ck_idempotency_key_expiry CHECK (expires_at > created_at)
);

-- The cleanup deletes expired rows in batches, oldest first.
CREATE INDEX ix_idempotency_key_expires_at ON idempotency_key (expires_at);

-- A row is claimed first and gets its response at the end of the same transaction. The check runs at
-- commit, so no transaction can commit a claimed key without a saved response.
CREATE FUNCTION idempotency_key_require_response() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF EXISTS (SELECT 1 FROM idempotency_key WHERE id = NEW.id AND response_status IS NULL) THEN
        RAISE EXCEPTION 'idempotency key % has no saved response at commit', NEW.id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END
$$;

CREATE CONSTRAINT TRIGGER tr_idempotency_key_response_required
    AFTER INSERT OR UPDATE ON idempotency_key
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION idempotency_key_require_response();
