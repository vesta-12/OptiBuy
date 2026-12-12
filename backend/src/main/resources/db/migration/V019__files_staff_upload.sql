-- D-42: a product picture that the platform staff uploads belongs to no organization.
ALTER TABLE stored_file ALTER COLUMN organization_id DROP NOT NULL;
