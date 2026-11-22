-- D-36: a cafe looks for a supplier outside the platform (docs/api/10-sourcing.md). The requests and their candidates are
-- private to the cafe and live sourcing.retention (30 days); the list of contacts that were already invited does not.

CREATE TABLE sourcing_request (
    id                 uuid        NOT NULL,
    organization_id    uuid        NOT NULL,
    created_by_user_id uuid,
    query              text        NOT NULL,
    quantity           text,
    note               text,
    language           varchar(8)  NOT NULL,
    category_id        uuid,
    message            text        NOT NULL,
    created_at         timestamptz NOT NULL,
    CONSTRAINT pk_sourcing_request PRIMARY KEY (id),
    CONSTRAINT fk_sourcing_request_organization FOREIGN KEY (organization_id) REFERENCES organization (id) ON DELETE CASCADE,
    CONSTRAINT fk_sourcing_request_user FOREIGN KEY (created_by_user_id) REFERENCES user_account (id) ON DELETE SET NULL,
    CONSTRAINT fk_sourcing_request_category FOREIGN KEY (category_id) REFERENCES category (id) ON DELETE SET NULL,
    CONSTRAINT ck_sourcing_request_language CHECK (language IN ('ru', 'kk'))
);

CREATE INDEX ix_sourcing_request_organization ON sourcing_request (organization_id, created_at);

-- A candidate is found by search, not a supplier of the catalog. contacts: [{channel, value, display, derived}], reasons:
-- [text], contacted_channels: ["WHATSAPP", ...] where the cafe pressed "write".
CREATE TABLE sourcing_candidate (
    id                 uuid        NOT NULL,
    request_id         uuid        NOT NULL,
    position           integer     NOT NULL,
    name               text        NOT NULL,
    address            text,
    source             varchar(16) NOT NULL,
    source_url         text,
    reasons            jsonb       NOT NULL DEFAULT '[]'::jsonb,
    contacts           jsonb       NOT NULL DEFAULT '[]'::jsonb,
    contacted_channels jsonb       NOT NULL DEFAULT '[]'::jsonb,
    first_contacted_at timestamptz,
    CONSTRAINT pk_sourcing_candidate PRIMARY KEY (id),
    CONSTRAINT fk_sourcing_candidate_request FOREIGN KEY (request_id) REFERENCES sourcing_request (id) ON DELETE CASCADE,
    CONSTRAINT ck_sourcing_candidate_source CHECK (source IN ('TWOGIS', 'WEB')),
    CONSTRAINT uq_sourcing_candidate_position UNIQUE (request_id, position)
);

-- Contacts that were already invited, as HMAC-SHA256 of the normalized contact: one invitation per supplier for all time.
-- No foreign key and no cleanup: the row outlives the request that caused it.
CREATE TABLE sourcing_contacted (
    contact_hash       bytea       NOT NULL,
    first_contacted_at timestamptz NOT NULL,
    CONSTRAINT pk_sourcing_contacted PRIMARY KEY (contact_hash)
);

-- One anonymous invitation. recipient is cleared when the notice is finished; it carries no cafe data, only the product
-- name of the query.
CREATE TABLE sourcing_notice (
    id           uuid        NOT NULL,
    candidate_id uuid,
    channel      varchar(16) NOT NULL,
    recipient    text,
    query        text        NOT NULL,
    language     varchar(8)  NOT NULL,
    send_after   timestamptz NOT NULL,
    status       varchar(16) NOT NULL,
    attempts     integer     NOT NULL DEFAULT 0,
    created_at   timestamptz NOT NULL,
    finished_at  timestamptz,
    CONSTRAINT pk_sourcing_notice PRIMARY KEY (id),
    CONSTRAINT fk_sourcing_notice_candidate FOREIGN KEY (candidate_id) REFERENCES sourcing_candidate (id) ON DELETE SET NULL,
    CONSTRAINT ck_sourcing_notice_channel CHECK (channel IN ('EMAIL', 'WHATSAPP')),
    CONSTRAINT ck_sourcing_notice_language CHECK (language IN ('ru', 'kk')),
    CONSTRAINT ck_sourcing_notice_status CHECK (status IN ('PENDING', 'QUEUED', 'SENT', 'NO_CHANNEL', 'FAILED'))
);

CREATE INDEX ix_sourcing_notice_due ON sourcing_notice (status, send_after);
