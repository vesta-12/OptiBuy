-- D-42: closed registration (applications), moderation of accounts, platform settings, journal of service actions.
-- The contract: docs/api/12-platform-admin.md.

-- user_account: how to reach the person, whether the sign-in is closed, and whether the password was given by staff.
ALTER TABLE user_account
    ADD COLUMN phone                varchar(32),
    ADD COLUMN blocked_at           timestamptz,
    ADD COLUMN blocked_reason       varchar(500),
    ADD COLUMN must_change_password boolean NOT NULL DEFAULT false,
    ADD COLUMN last_login_at        timestamptz;

-- An application of a visitor of the landing. Personal data: read by staff only, never logged.
CREATE TABLE registration_application (
    id                 uuid         NOT NULL,
    phone              varchar(32)  NOT NULL,
    email              varchar(320) NOT NULL,
    organization_name  varchar(200) NOT NULL,
    client_type        varchar(32)  NOT NULL,
    status             varchar(32)  NOT NULL DEFAULT 'NEW',
    rejection_reason   varchar(500),
    created_at         timestamptz  NOT NULL,
    handled_at         timestamptz,
    handled_by_user_id uuid,
    created_user_id    uuid,
    version            bigint       NOT NULL,
    CONSTRAINT pk_registration_application PRIMARY KEY (id),
    CONSTRAINT fk_registration_application_handler FOREIGN KEY (handled_by_user_id) REFERENCES user_account (id),
    CONSTRAINT fk_registration_application_user FOREIGN KEY (created_user_id) REFERENCES user_account (id),
    CONSTRAINT ck_registration_application_type CHECK (client_type IN ('CAFE', 'SUPPLIER')),
    CONSTRAINT ck_registration_application_status CHECK (status IN ('NEW', 'APPROVED', 'REJECTED')),
    CONSTRAINT ck_registration_application_name CHECK (btrim(organization_name) <> ''),
    CONSTRAINT ck_registration_application_handled CHECK ((status = 'NEW') = (handled_at IS NULL))
);
CREATE INDEX ix_registration_application_status ON registration_application (status, created_at DESC);
CREATE INDEX ix_registration_application_email ON registration_application (email);

-- One row: the settings that staff changes from the admin panel.
CREATE TABLE platform_setting (
    id                 smallint    NOT NULL DEFAULT 1,
    show_demo_data     boolean     NOT NULL DEFAULT true,
    updated_at         timestamptz NOT NULL,
    updated_by_user_id uuid,
    version            bigint      NOT NULL DEFAULT 0,
    CONSTRAINT pk_platform_setting PRIMARY KEY (id),
    CONSTRAINT ck_platform_setting_one_row CHECK (id = 1)
);
INSERT INTO platform_setting (id, show_demo_data, updated_at) VALUES (1, true, now());

-- The journal: rows are only added. No link to user_account: the staff module does not know identity.
-- details: names of the changed fields and safe values; never a phone, an e-mail or a password.
CREATE TABLE staff_action (
    id            uuid         NOT NULL,
    at            timestamptz  NOT NULL,
    actor_user_id uuid,
    action        varchar(64)  NOT NULL,
    entity_type   varchar(32)  NOT NULL,
    entity_id     uuid,
    entity_label  varchar(300),
    details       jsonb        NOT NULL DEFAULT '{}',
    CONSTRAINT pk_staff_action PRIMARY KEY (id),
    CONSTRAINT ck_staff_action_details CHECK (jsonb_typeof(details) = 'object')
);
CREATE INDEX ix_staff_action_at ON staff_action (at DESC, id);
CREATE INDEX ix_staff_action_entity ON staff_action (entity_type, entity_id);
