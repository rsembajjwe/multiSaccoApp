ALTER TABLE sacco_official_assignments DROP CONSTRAINT ck_sacco_official_office;

ALTER TABLE sacco_official_assignments
    ADD CONSTRAINT ck_sacco_official_office
    CHECK (office IN ('chairperson', 'vice-chairperson', 'secretary', 'treasurer'));

ALTER TABLE loans
    ADD COLUMN IF NOT EXISTS paper_approved_by_vice_chairperson BOOLEAN NOT NULL DEFAULT FALSE;
