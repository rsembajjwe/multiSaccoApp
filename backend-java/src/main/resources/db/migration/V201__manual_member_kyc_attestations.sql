ALTER TABLE member_documents ADD COLUMN verification_method VARCHAR(32);
ALTER TABLE member_documents ADD COLUMN presence_method VARCHAR(32);
ALTER TABLE member_documents ADD COLUMN consent_confirmed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE member_documents ADD COLUMN original_document_seen BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE member_documents ADD COLUMN identity_details_match BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE member_documents ADD COLUMN photo_match BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE members ADD COLUMN kyc_independent_review_confirmed BOOLEAN NOT NULL DEFAULT FALSE;

