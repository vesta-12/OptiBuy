-- D-40 (docs/api/11-analytics.md): statistics of a supplier, the year of a cafe, pseudonymous product analytics, the rating of
-- the app. Nothing from V001-V016 is changed except one new nullable column of purchase and one index of sub_order.

-- the earliest line of the cart at checkout: "from the first line to the checkout" (medianPurchaseMinutes); old purchases: null
ALTER TABLE purchase ADD COLUMN cart_started_at timestamptz;

-- statistics of a supplier by suppliers and days (the supplier id first): sub-orders of a period
CREATE INDEX ix_sub_order_supplier_created ON sub_order (supplier_id, created_at);

-- What a cafe looked at or put into the cart, once per cafe, object and day (Almaty). The row is the whole fact: counting the
-- rows gives the funnel, counting the different cafes gives "viewed". offer_id is the nil UUID for a profile view.
CREATE TABLE analytics_supplier_daily (
    supplier_id          uuid        NOT NULL,
    day                  date        NOT NULL,
    cafe_organization_id uuid        NOT NULL,
    kind                 varchar(16) NOT NULL,
    offer_id             uuid        NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    CONSTRAINT pk_analytics_supplier_daily PRIMARY KEY (supplier_id, day, cafe_organization_id, kind, offer_id),
    CONSTRAINT fk_analytics_supplier_daily_supplier FOREIGN KEY (supplier_id) REFERENCES supplier (id) ON DELETE CASCADE,
    CONSTRAINT fk_analytics_supplier_daily_cafe FOREIGN KEY (cafe_organization_id) REFERENCES organization (id) ON DELETE CASCADE,
    CONSTRAINT ck_analytics_supplier_daily_kind CHECK (kind IN ('PROFILE_VIEW', 'OFFER_VIEW', 'CART_ADD'))
);

-- Active time of a user on the purchase screens: seconds by organization, user, day (Almaty) and area. The cafe's own data.
CREATE TABLE cafe_activity_daily (
    organization_id uuid        NOT NULL,
    user_id         uuid        NOT NULL,
    day             date        NOT NULL,
    area            varchar(16) NOT NULL,
    seconds         integer     NOT NULL,
    CONSTRAINT pk_cafe_activity_daily PRIMARY KEY (organization_id, user_id, day, area),
    CONSTRAINT fk_cafe_activity_daily_organization FOREIGN KEY (organization_id) REFERENCES organization (id) ON DELETE CASCADE,
    CONSTRAINT fk_cafe_activity_daily_user FOREIGN KEY (user_id) REFERENCES user_account (id) ON DELETE CASCADE,
    CONSTRAINT ck_cafe_activity_daily_area CHECK (area IN ('CATALOG', 'PRODUCT', 'SUPPLIERS', 'CART', 'CHECKOUT', 'PURCHASES', 'SOURCING')),
    CONSTRAINT ck_cafe_activity_daily_seconds CHECK (seconds >= 0)
);

CREATE INDEX ix_cafe_activity_daily_user_day ON cafe_activity_daily (user_id, day);
CREATE INDEX ix_cafe_activity_daily_day ON cafe_activity_daily (day);

-- Pseudonymous product analytics. No table below has a column that names a user, an organization, a branch, an address or a
-- device: the only link is the key, an HMAC of the user id under a secret that lives in the environment of the server.
CREATE TABLE analytics_subject (
    id         uuid        NOT NULL,
    created_at timestamptz NOT NULL,
    CONSTRAINT pk_analytics_subject PRIMARY KEY (id)
);

CREATE TABLE analytics_subject_key (
    key        bytea NOT NULL,
    subject_id uuid  NOT NULL,
    CONSTRAINT pk_analytics_subject_key PRIMARY KEY (key),
    CONSTRAINT fk_analytics_subject_key_subject FOREIGN KEY (subject_id) REFERENCES analytics_subject (id) ON DELETE CASCADE,
    CONSTRAINT uq_analytics_subject_key_subject UNIQUE (subject_id)
);

CREATE TABLE analytics_event (
    id          bigint GENERATED ALWAYS AS IDENTITY,
    subject_id  uuid          NOT NULL,
    name        varchar(16)   NOT NULL,
    at          timestamptz   NOT NULL,
    page        varchar(100)  NOT NULL,
    role        varchar(16)   NOT NULL,
    step        varchar(24),
    key         varchar(40),
    duration_ms integer,
    value       numeric(14, 3),
    CONSTRAINT pk_analytics_event PRIMARY KEY (id),
    CONSTRAINT fk_analytics_event_subject FOREIGN KEY (subject_id) REFERENCES analytics_subject (id) ON DELETE CASCADE,
    CONSTRAINT ck_analytics_event_name CHECK (name IN ('PAGE_VIEW', 'FUNNEL_STEP', 'ACTION', 'TIMING', 'CLIENT_ERROR')),
    CONSTRAINT ck_analytics_event_role CHECK (role IN ('CAFE', 'SUPPLIER', 'OPERATOR', 'GUEST')),
    CONSTRAINT ck_analytics_event_duration CHECK (duration_ms IS NULL OR duration_ms BETWEEN 0 AND 3600000),
    CONSTRAINT ck_analytics_event_value CHECK (value IS NULL OR value BETWEEN 0 AND 1000000)
);

CREATE INDEX ix_analytics_event_at ON analytics_event (at);
CREATE INDEX ix_analytics_event_subject ON analytics_event (subject_id);

CREATE TABLE app_rating (
    id         uuid          NOT NULL,
    subject_id uuid          NOT NULL,
    rating     varchar(8)    NOT NULL,
    comment    varchar(1000),
    context    varchar(16)   NOT NULL,
    created_at timestamptz   NOT NULL,
    CONSTRAINT pk_app_rating PRIMARY KEY (id),
    CONSTRAINT fk_app_rating_subject FOREIGN KEY (subject_id) REFERENCES analytics_subject (id) ON DELETE CASCADE,
    CONSTRAINT ck_app_rating_rating CHECK (rating IN ('BAD', 'OK', 'GOOD')),
    CONSTRAINT ck_app_rating_context CHECK (context IN ('CHECKOUT'))
);

CREATE INDEX ix_app_rating_created ON app_rating (created_at);
