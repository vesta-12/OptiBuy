-- D-37: the address of the warehouse or office of a supplier, shown to cafes (docs/api/06-supplier.md). The same shape as the
-- address of a branch. The legal address of the organization is a different thing and is not here.
-- The bounding box of Almaty below (lat 42.9..43.6, lng 76.6..77.3) is the one in kz.optibuy.shared.geo.AlmatyArea.

ALTER TABLE supplier
    ADD COLUMN address_city     varchar(16),
    ADD COLUMN address_street   varchar(200),
    ADD COLUMN address_building varchar(50),
    ADD COLUMN address_unit     varchar(50),
    ADD COLUMN address_comment  varchar(500),
    ADD COLUMN address_lat      numeric(9, 6),
    ADD COLUMN address_lng      numeric(9, 6),
    ADD CONSTRAINT ck_supplier_address_city CHECK (address_city IS NULL OR address_city IN ('ALMATY')),
    ADD CONSTRAINT ck_supplier_address_whole CHECK (
        (address_street IS NULL) = (address_building IS NULL) AND (address_street IS NULL) = (address_city IS NULL)),
    ADD CONSTRAINT ck_supplier_address_point CHECK ((address_lat IS NULL) = (address_lng IS NULL)),
    ADD CONSTRAINT ck_supplier_address_almaty CHECK (
        address_lat IS NULL OR (address_lat BETWEEN 42.9 AND 43.6 AND address_lng BETWEEN 76.6 AND 77.3));
