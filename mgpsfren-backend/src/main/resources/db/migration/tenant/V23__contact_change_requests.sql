-- V23__contact_change_requests.sql
-- Parents propose changes to their child's emergency contacts and authorised pickup list;
-- the school approves (applied to student_details) or rejects them. Names and phones are
-- stored encrypted by the application, like the rest of the child record.
CREATE TABLE IF NOT EXISTS contact_change_requests (
    id UUID PRIMARY KEY,
    student_id UUID NOT NULL REFERENCES students(id) ON DELETE CASCADE,
    requested_by UUID NOT NULL,
    requested_by_name VARCHAR(200),
    emergency_name TEXT,
    emergency_phone TEXT,
    emergency_relation VARCHAR(30),
    guardian2_name TEXT,
    guardian2_phone TEXT,
    guardian2_relation VARCHAR(30),
    pickup_people TEXT,
    parent_note VARCHAR(500),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    decided_by_name VARCHAR(200),
    decided_at TIMESTAMP,
    decision_note VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_contact_change_status ON contact_change_requests (status, created_at);
CREATE INDEX IF NOT EXISTS idx_contact_change_student ON contact_change_requests (student_id, created_at);
