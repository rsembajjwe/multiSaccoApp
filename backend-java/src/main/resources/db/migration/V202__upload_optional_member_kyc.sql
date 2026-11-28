ALTER TABLE members ADD COLUMN kyc_verification_method VARCHAR(32);
ALTER TABLE members ADD COLUMN kyc_presence_method VARCHAR(32);
ALTER TABLE members ADD COLUMN kyc_consent_confirmed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE members ADD COLUMN kyc_original_document_seen BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE members ADD COLUMN kyc_identity_details_match BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE members ADD COLUMN kyc_photo_match BOOLEAN NOT NULL DEFAULT FALSE;

