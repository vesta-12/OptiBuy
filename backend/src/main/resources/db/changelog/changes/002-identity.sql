--liquibase formatted sql

--changeset optibuy:002-identity-user-account
CREATE TABLE user_account (
    id            uuid         NOT NULL,
    email         varchar(320) NOT NULL,
    password_hash varchar(255) NOT NULL,
    display_name  varchar(200) NOT NULL,
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL,
    version       bigint       NOT NULL,
    CONSTRAINT pk_user_account PRIMARY KEY (id),
    CONSTRAINT uq_user_account_email UNIQUE (email),
    -- The application stores trimmed, lower-cased e-mails. The check only guards the ASCII part,
    -- so that DB lower() and Java toLowerCase() can never disagree about a non-ASCII e-mail.
    CONSTRAINT ck_user_account_email_normalized CHECK (email = btrim(email) AND email <> '' AND email !~ '[A-Z]')
);
--rollback DROP TABLE user_account;

--changeset optibuy:002-identity-organization
CREATE TABLE organization (
    id         uuid         NOT NULL,
    name       varchar(200) NOT NULL,
    type       varchar(32)  NOT NULL,
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL,
    version    bigint       NOT NULL,
    CONSTRAINT pk_organization PRIMARY KEY (id),
    CONSTRAINT ck_organization_type CHECK (type IN ('CAFE', 'SUPPLIER')),
    CONSTRAINT ck_organization_name_not_blank CHECK (btrim(name) <> '')
);
--rollback DROP TABLE organization;

--changeset optibuy:002-identity-organization-membership
CREATE TABLE organization_membership (
    id              uuid        NOT NULL,
    organization_id uuid        NOT NULL,
    user_id         uuid        NOT NULL,
    role            varchar(32) NOT NULL,
    created_at      timestamptz NOT NULL,
    CONSTRAINT pk_organization_membership PRIMARY KEY (id),
    CONSTRAINT fk_membership_organization FOREIGN KEY (organization_id) REFERENCES organization (id),
    CONSTRAINT fk_membership_user FOREIGN KEY (user_id) REFERENCES user_account (id),
    -- Also serves lookups by organization_id (leading column).
    CONSTRAINT uq_membership_organization_user UNIQUE (organization_id, user_id),
    CONSTRAINT ck_membership_role CHECK (role IN ('OWNER', 'MEMBER'))
);

CREATE INDEX ix_membership_user_id ON organization_membership (user_id);
--rollback DROP TABLE organization_membership;
