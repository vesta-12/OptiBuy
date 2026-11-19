-- D-32: files of the platform (product pictures first) and the moderation of products made by suppliers.

-- A file of an organization. The bytes are in the store chosen by optibuy.files.store: "s3" keeps them under storage_key
-- in the bucket, "db" keeps them in stored_file_blob. The record is the same either way. Only PRODUCT_IMAGE is written
-- so far; the other purposes of docs/api/07-files.md are listed so that their tasks need no migration.
CREATE TABLE stored_file (
    id              uuid         NOT NULL,
    organization_id uuid         NOT NULL,
    purpose         varchar(32)  NOT NULL,
    name            varchar(255) NOT NULL,
    content_type    varchar(100) NOT NULL,
    size_bytes      bigint       NOT NULL,
    status          varchar(16)  NOT NULL DEFAULT 'READY',
    -- random, never built from the name of the file; the id of the file for the "db" store
    storage_key     varchar(200) NOT NULL,
    created_by      uuid,
    created_at      timestamptz  NOT NULL,
    CONSTRAINT pk_stored_file PRIMARY KEY (id),
    CONSTRAINT fk_stored_file_organization FOREIGN KEY (organization_id) REFERENCES organization (id),
    CONSTRAINT fk_stored_file_created_by FOREIGN KEY (created_by) REFERENCES user_account (id),
    CONSTRAINT ck_stored_file_purpose CHECK (purpose IN ('DOCUMENT', 'VERIFICATION', 'PRICE_LIST', 'LOGO', 'PRODUCT_IMAGE')),
    CONSTRAINT ck_stored_file_status CHECK (status IN ('PROCESSING', 'READY', 'REJECTED')),
    CONSTRAINT ck_stored_file_size CHECK (size_bytes >= 0),
    CONSTRAINT ck_stored_file_name_not_blank CHECK (btrim(name) <> '')
);

CREATE INDEX ix_stored_file_organization_id ON stored_file (organization_id);

-- The bytes of a file of the "db" store (the Render stand has no S3).
CREATE TABLE stored_file_blob (
    file_id uuid  NOT NULL,
    bytes   bytea NOT NULL,
    CONSTRAINT pk_stored_file_blob PRIMARY KEY (file_id),
    CONSTRAINT fk_stored_file_blob_file FOREIGN KEY (file_id) REFERENCES stored_file (id) ON DELETE CASCADE
);

-- Moderation of a product that a supplier made (D-32, docs/api/08-admin.md).
ALTER TABLE product
    ADD COLUMN created_by_user_id  uuid,
    ADD COLUMN updated_by_user_id  uuid,
    ADD COLUMN reviewed_at         timestamptz,
    ADD COLUMN reviewed_by_user_id uuid,
    -- a product merged into another one: archived, and this is where its offers went
    ADD COLUMN merged_into_product_id uuid,
    ADD CONSTRAINT fk_product_created_by_user FOREIGN KEY (created_by_user_id) REFERENCES user_account (id),
    ADD CONSTRAINT fk_product_updated_by_user FOREIGN KEY (updated_by_user_id) REFERENCES user_account (id),
    ADD CONSTRAINT fk_product_reviewed_by_user FOREIGN KEY (reviewed_by_user_id) REFERENCES user_account (id),
    ADD CONSTRAINT fk_product_merged_into FOREIGN KEY (merged_into_product_id) REFERENCES product (id),
    ADD CONSTRAINT ck_product_merged_not_self CHECK (merged_into_product_id IS NULL OR merged_into_product_id <> id);

-- the queue of the operator: unreviewed products, oldest first
CREATE INDEX ix_product_unreviewed_created ON product (created_at) WHERE review_status = 'UNREVIEWED';
CREATE INDEX ix_offer_product_id ON offer (product_id);
