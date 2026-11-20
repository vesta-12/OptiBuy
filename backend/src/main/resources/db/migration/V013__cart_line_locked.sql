-- D-35: the optimizer of the checkout. A cart line may be "only this product" (the optimizer never replaces it with an
-- alternative of another brand), and a purchase remembers the plan the user chose and the conditions it was calculated with.
-- Nothing from V001-V012 is changed.

ALTER TABLE cart_line
    ADD COLUMN locked boolean NOT NULL DEFAULT false;

ALTER TABLE purchase
    ADD COLUMN options jsonb,
    DROP CONSTRAINT ck_purchase_plan,
    ADD CONSTRAINT ck_purchase_plan CHECK (plan IN ('AS_IS', 'CHEAPEST', 'FEWER_DELIVERIES', 'MY_SUPPLIERS', 'LEGACY'));
