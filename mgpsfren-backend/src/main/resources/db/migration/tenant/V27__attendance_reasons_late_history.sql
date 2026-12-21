-- #71 Attendance: absence reasons, late arrival time, who marked, parent contact, and a change log.
ALTER TABLE student_attendance_records ADD COLUMN IF NOT EXISTS absence_reason VARCHAR(20);
ALTER TABLE student_attendance_records ADD COLUMN IF NOT EXISTS arrived_at TIME;
ALTER TABLE student_attendance_records ADD COLUMN IF NOT EXISTS marked_by UUID;
ALTER TABLE student_attendance_records ADD COLUMN IF NOT EXISTS marked_by_name VARCHAR(150);
ALTER TABLE student_attendance_records ADD COLUMN IF NOT EXISTS parent_contacted_at TIMESTAMP;

-- Every change to a mark that was already saved: who, when, from what to what, and why (required after the edit window).
CREATE TABLE IF NOT EXISTS student_attendance_changes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID,
    student_id UUID NOT NULL REFERENCES students(id) ON DELETE CASCADE,
    attendance_date DATE NOT NULL,
    old_status VARCHAR(20),
    new_status VARCHAR(20) NOT NULL,
    old_reason VARCHAR(20),
    new_reason VARCHAR(20),
    note TEXT,
    after_window BOOLEAN NOT NULL DEFAULT FALSE,
    changed_by UUID,
    changed_by_name VARCHAR(150),
    changed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_attendance_changes_student_date ON student_attendance_changes(student_id, attendance_date);
CREATE INDEX IF NOT EXISTS idx_student_attendance_student_date ON student_attendance_records(student_id, attendance_date);
