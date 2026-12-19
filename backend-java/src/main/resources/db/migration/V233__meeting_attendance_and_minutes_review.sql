ALTER TABLE governance_meetings
    ADD COLUMN minutes_state VARCHAR(24) NOT NULL DEFAULT 'draft',
    ADD COLUMN minutes_submitted_by VARCHAR(80),
    ADD COLUMN minutes_reviewed_by VARCHAR(80),
    ADD COLUMN minutes_reviewed_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN minutes_review_note TEXT;

UPDATE governance_meetings
SET minutes_state = 'legacy'
WHERE minutes IS NOT NULL AND TRIM(minutes) <> '';

CREATE TABLE governance_meeting_attendance (
    meeting_id VARCHAR(80) NOT NULL REFERENCES governance_meetings(id) ON DELETE CASCADE,
    member_id VARCHAR(80) NOT NULL,
    attendance_status VARCHAR(16) NOT NULL CHECK (attendance_status IN ('present', 'absent', 'excused')),
    PRIMARY KEY (meeting_id, member_id)
);
