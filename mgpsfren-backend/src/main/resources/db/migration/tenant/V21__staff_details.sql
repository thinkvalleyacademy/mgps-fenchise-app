-- V21__staff_details.sql
-- The rest of a staff member's record, beside staff_members: emergency contact, identity
-- document, subjects taught; and their documents (ID, certificates). Personal values are
-- encrypted at rest by the application.

CREATE TABLE IF NOT EXISTS staff_details (
    staff_id UUID PRIMARY KEY REFERENCES staff_members(id) ON DELETE CASCADE,
    gender VARCHAR(10),
    blood_group TEXT,
    emergency_name TEXT,
    emergency_phone TEXT,
    emergency_relation VARCHAR(30),
    id_type VARCHAR(20),
    id_number TEXT,
    subject_ids TEXT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS staff_documents (
    id UUID PRIMARY KEY,
    staff_id UUID NOT NULL REFERENCES staff_members(id) ON DELETE CASCADE,
    school_id UUID NOT NULL,
    document_type VARCHAR(60) NOT NULL,
    file_name VARCHAR(255),
    file_url TEXT NOT NULL,
    remarks TEXT,
    uploaded_by UUID,
    uploaded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_staff_documents_staff ON staff_documents (staff_id);
