ALTER TABLE sacco_sms_schedules
    ADD COLUMN email_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN email_recipients INTEGER NOT NULL DEFAULT 0;
