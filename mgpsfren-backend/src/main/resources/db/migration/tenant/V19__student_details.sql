-- V19__student_details.sql
-- The rest of a child's record, kept beside the core students row (one row per child):
-- both guardians, emergency contact, who may collect the child, health, previous school
-- and transport. Plus a per-session counter so admission numbers run in order.

CREATE TABLE IF NOT EXISTS student_details (
    student_id UUID PRIMARY KEY REFERENCES students(id) ON DELETE CASCADE,
    parent_relation VARCHAR(30),
    guardian2_name TEXT,
    guardian2_phone TEXT,
    guardian2_relation VARCHAR(30),
    emergency_name TEXT,
    emergency_phone TEXT,
    emergency_relation VARCHAR(30),
    pickup_people TEXT,
    blood_group VARCHAR(5),
    allergies TEXT,
    immunisation_status VARCHAR(20),
    immunisation_notes TEXT,
    previous_school TEXT,
    transport_mode VARCHAR(20),
    transport_route TEXT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS student_admission_counters (
    school_id UUID NOT NULL,
    session_label VARCHAR(20) NOT NULL,
    last_number INT NOT NULL DEFAULT 0,
    PRIMARY KEY (school_id, session_label)
);

CREATE INDEX IF NOT EXISTS idx_students_parent_phone ON students (school_id, parent_phone);
