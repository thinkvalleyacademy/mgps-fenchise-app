-- V21: admissions pipeline (#56, #42). Master database.
-- Production master uses Hibernate's schema update; this keeps Flyway-managed environments in step.
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS school_id UUID;
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS source VARCHAR(20);
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS child_name VARCHAR(150);
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS child_dob DATE;
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS owner_user_id UUID;
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS owner_name VARCHAR(150);
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS next_follow_up DATE;
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS lost_reason VARCHAR(300);
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS first_contact_at TIMESTAMP;
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS duplicate_of UUID;
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS converted_student_id UUID;
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS converted_at TIMESTAMP;
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS reminded_on DATE;
ALTER TABLE enquiries ADD COLUMN IF NOT EXISTS sla_alerted_at TIMESTAMP;
CREATE INDEX IF NOT EXISTS idx_enquiries_school ON enquiries(school_id);

CREATE TABLE IF NOT EXISTS enquiry_events (
    id UUID PRIMARY KEY,
    enquiry_id UUID NOT NULL,
    event_at TIMESTAMP NOT NULL,
    by_user_id UUID,
    by_name VARCHAR(150),
    type VARCHAR(20) NOT NULL,
    detail TEXT
);
CREATE INDEX IF NOT EXISTS idx_enquiry_events_enquiry ON enquiry_events(enquiry_id, event_at);
