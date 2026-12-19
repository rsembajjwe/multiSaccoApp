ALTER TABLE members
    ADD COLUMN IF NOT EXISTS gender VARCHAR(24);

ALTER TABLE members
    DROP CONSTRAINT IF EXISTS ck_members_gender;

ALTER TABLE members
    ADD CONSTRAINT ck_members_gender
        CHECK (gender IS NULL OR gender IN ('male', 'female', 'other', 'prefer_not_to_say'));

CREATE INDEX IF NOT EXISTS idx_members_tenant_gender
    ON members (tenant_id, gender);
