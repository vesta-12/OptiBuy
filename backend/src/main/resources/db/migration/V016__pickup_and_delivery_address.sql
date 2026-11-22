-- D-38: a supplier may allow pickup from its warehouse or office (the address is the supplier address of D-37); a cafe marks a
-- supplier group of its cart as "pickup" (the group has no delivery then). D-39: a sub-order remembers how it is fulfilled and
-- where it is delivered. Nothing from V001-V015 is changed; old rows get the defaults below, which is what they always were:
-- delivery to the address of the branch (read from the purchase snapshot, see PurchaseViews).

ALTER TABLE delivery_terms
    ADD COLUMN pickup_available boolean NOT NULL DEFAULT false,
    ADD COLUMN pickup_note_ru   varchar(500),
    ADD COLUMN pickup_note_kk   varchar(500),
    ADD CONSTRAINT ck_delivery_terms_pickup_note CHECK (pickup_note_ru IS NOT NULL OR pickup_note_kk IS NULL);

-- the "pickup" flag of a supplier in the active cart; a flag without lines of the supplier in the cart is removed with the last line
CREATE TABLE cart_supplier_pickup (
    cart_id     uuid NOT NULL,
    supplier_id uuid NOT NULL,
    CONSTRAINT pk_cart_supplier_pickup PRIMARY KEY (cart_id, supplier_id),
    CONSTRAINT fk_cart_supplier_pickup_cart FOREIGN KEY (cart_id) REFERENCES cart (id) ON DELETE CASCADE,
    CONSTRAINT fk_cart_supplier_pickup_supplier FOREIGN KEY (supplier_id) REFERENCES supplier (id)
);

ALTER TABLE sub_order
    ADD COLUMN fulfillment               varchar(16) NOT NULL DEFAULT 'DELIVERY',
    ADD COLUMN pickup_address            text,
    ADD COLUMN delivery_address          jsonb,
    ADD COLUMN delivery_address_changed  boolean     NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_sub_order_fulfillment CHECK (fulfillment IN ('DELIVERY', 'PICKUP')),
    ADD CONSTRAINT ck_sub_order_pickup_address CHECK (fulfillment = 'PICKUP' OR pickup_address IS NULL),
    ADD CONSTRAINT ck_sub_order_delivery_address CHECK (fulfillment = 'DELIVERY' OR delivery_address IS NULL),
    ADD CONSTRAINT ck_sub_order_address_object CHECK (delivery_address IS NULL OR jsonb_typeof(delivery_address) = 'object');
