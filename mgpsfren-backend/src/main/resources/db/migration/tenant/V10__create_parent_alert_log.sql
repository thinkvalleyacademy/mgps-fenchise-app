-- V10__create_parent_alert_log.sql
-- Remembers which automatic parent notices (absence, fee due, fee reminder)
-- were already sent, so a re-run of the daily job never sends a duplicate.
-- alert_key examples:
--   ABSENT:<student_id>:2026-12-01
--   FEE_DUE_SOON:<student_fee_id>:2026-12-05
--   FEE_REMINDER:<student_id>:<bucket>

CREATE TABLE IF NOT EXISTS parent_alert_log (
    alert_key VARCHAR(200) PRIMARY KEY,
    school_id UUID NOT NULL,
    recipients INT NOT NULL DEFAULT 0,
    sent_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_parent_alert_log_sent_at ON parent_alert_log(sent_at);
