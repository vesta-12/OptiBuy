-- D-35: a cafe marks a supplier of the catalog "mine" or "blocked". One mark per (cafe, supplier); the new mark replaces
-- the old one. supplier_id is a published supplier of the catalog, checked by the service: a profile may be unpublished
-- later without erasing the choice of the cafe.
CREATE TABLE supplier_mark (
    organization_id   uuid        NOT NULL,
    supplier_id       uuid        NOT NULL,
    mark              varchar(16) NOT NULL,
    marked_by_user_id uuid        NOT NULL,
    marked_at         timestamptz NOT NULL,
    CONSTRAINT pk_supplier_mark PRIMARY KEY (organization_id, supplier_id),
    CONSTRAINT fk_supplier_mark_organization FOREIGN KEY (organization_id) REFERENCES organization (id) ON DELETE CASCADE,
    CONSTRAINT fk_supplier_mark_supplier FOREIGN KEY (supplier_id) REFERENCES supplier (id) ON DELETE CASCADE,
    CONSTRAINT fk_supplier_mark_user FOREIGN KEY (marked_by_user_id) REFERENCES user_account (id),
    CONSTRAINT ck_supplier_mark_mark CHECK (mark IN ('MINE', 'BLOCKED'))
);

CREATE INDEX ix_supplier_mark_supplier ON supplier_mark (supplier_id);
