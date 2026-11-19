-- Onboarding tour state (D-31): one row per user, written by the user's own PUT /api/auth/me/tour.
-- New users get a row {active: true, seen: {}} in the registration transaction. A user without a row
-- (registered before D-31, demo accounts) is read as {active: false, seen: []}: the tour never starts for them.

CREATE TABLE user_tour (
    user_id    uuid        NOT NULL,
    active     boolean     NOT NULL,
    -- Keys of the pages whose hints were shown. The server does not interpret them; the API checks their format.
    seen       text[]      NOT NULL DEFAULT '{}',
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_user_tour PRIMARY KEY (user_id),
    CONSTRAINT fk_user_tour_user FOREIGN KEY (user_id) REFERENCES user_account (id) ON DELETE CASCADE
);
