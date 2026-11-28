UPDATE members
SET status = 'active',
    updated_at = CURRENT_TIMESTAMP
WHERE status = 'pending_approval'
  AND kyc_status = 'verified'
  AND kyc_evidence_backed = TRUE
  AND kyc_independent_review_confirmed = TRUE
  AND kyc_verification_method = 'manual'
  AND kyc_presence_method IN ('in_person', 'video')
  AND kyc_consent_confirmed = TRUE
  AND kyc_original_document_seen = TRUE
  AND kyc_identity_details_match = TRUE
  AND kyc_photo_match = TRUE
  AND kyc_review_due_at >= CURRENT_DATE;
