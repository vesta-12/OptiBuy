-- D-33: the purchase is a shop cart. Offers can be sold by weight, a cart holds lines (offer x quantity), a purchase
-- can be saved under a title. Nothing from V001-V009 is changed; the old need tables stay (read-only history).

ALTER TABLE offer
    ADD COLUMN sold_by_weight boolean NOT NULL DEFAULT false,
    ADD COLUMN weight_step numeric(12, 3),
    ADD COLUMN weight_min numeric(12, 3),
    ADD CONSTRAINT ck_offer_weight CHECK (NOT sold_by_weight
        OR (price_per IN ('KG', 'L') AND weight_step > 0 AND weight_min >= weight_step)),
    ADD CONSTRAINT ck_offer_weight_fields CHECK (sold_by_weight OR (weight_step IS NULL AND weight_min IS NULL));

-- old needs are kept but never shown: one ACTIVE cart per branch from now on
ALTER TABLE cart DROP CONSTRAINT ck_cart_status;
UPDATE cart SET status = 'ABANDONED' WHERE status IN ('DRAFT', 'CALCULATED', 'RECALCULATION_REQUIRED');
ALTER TABLE cart ADD CONSTRAINT ck_cart_status CHECK (status IN ('DRAFT', 'CALCULATED', 'RECALCULATION_REQUIRED',
    'CHECKED_OUT', 'ACTIVE', 'ABANDONED'));
CREATE UNIQUE INDEX uq_cart_active_branch ON cart (branch_id) WHERE status = 'ACTIVE';

CREATE TABLE cart_line (
    id         uuid           NOT NULL,
    cart_id    uuid           NOT NULL,
    offer_id   uuid           NOT NULL,
    quantity   numeric(12, 3) NOT NULL,
    position   integer        NOT NULL,
    added_at   timestamptz    NOT NULL,
    updated_at timestamptz    NOT NULL,
    CONSTRAINT pk_cart_line PRIMARY KEY (id),
    CONSTRAINT fk_cart_line_cart FOREIGN KEY (cart_id) REFERENCES cart (id) ON DELETE CASCADE,
    CONSTRAINT fk_cart_line_offer FOREIGN KEY (offer_id) REFERENCES offer (id),
    CONSTRAINT ck_cart_line_quantity CHECK (quantity > 0),
    CONSTRAINT uq_cart_line_offer UNIQUE (cart_id, offer_id)
);
CREATE INDEX ix_cart_line_cart_id ON cart_line (cart_id);

ALTER TABLE purchase
    ALTER COLUMN calculation_id DROP NOT NULL,
    ALTER COLUMN variant_id DROP NOT NULL,
    ALTER COLUMN variant_snapshot DROP NOT NULL,
    ADD COLUMN plan varchar(32) NOT NULL DEFAULT 'LEGACY',
    ADD COLUMN totals jsonb,
    ADD COLUMN saved_title varchar(80),
    ADD COLUMN saved_at timestamptz,
    ADD COLUMN saved_by_user_id uuid,
    ADD CONSTRAINT fk_purchase_saved_by FOREIGN KEY (saved_by_user_id) REFERENCES user_account (id),
    ADD CONSTRAINT ck_purchase_plan CHECK (plan IN ('AS_IS', 'FEWER_DELIVERIES', 'LEGACY')),
    ADD CONSTRAINT ck_purchase_saved CHECK ((saved_title IS NULL) = (saved_at IS NULL)
        AND (saved_at IS NULL) = (saved_by_user_id IS NULL));
CREATE INDEX ix_purchase_saved ON purchase (organization_id, saved_at DESC) WHERE saved_at IS NOT NULL;
