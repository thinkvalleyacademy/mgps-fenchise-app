-- Users can hold more than one role (e.g. a principal who also teaches).
ALTER TABLE app_users ADD COLUMN IF NOT EXISTS additional_roles TEXT;

-- Simple uploaded timetables (image/PDF), visible to teachers, students and parents.
CREATE TABLE IF NOT EXISTS timetable_documents (
    id           UUID PRIMARY KEY,
    school_id    UUID         NOT NULL,
    class_id     UUID,
    title        VARCHAR(200) NOT NULL,
    file_url     VARCHAR(500) NOT NULL,
    file_name    VARCHAR(255),
    content_type VARCHAR(100),
    uploaded_by  UUID,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_timetable_documents_school ON timetable_documents (school_id, class_id);
