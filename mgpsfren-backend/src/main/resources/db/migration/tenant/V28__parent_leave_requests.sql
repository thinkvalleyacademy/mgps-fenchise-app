-- #84 Parents apply for leave and explain absences; class teachers approve.
CREATE TABLE IF NOT EXISTS leave_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    student_id UUID NOT NULL REFERENCES students(id) ON DELETE CASCADE,
    class_id UUID,
    parent_user_id UUID NOT NULL,
    parent_name VARCHAR(150),
    -- LEAVE: asked for ahead (or for today). EXPLANATION: the reason for a day already marked absent.
    kind VARCHAR(12) NOT NULL DEFAULT 'LEAVE',
    from_date DATE NOT NULL,
    to_date DATE NOT NULL,
    reason VARCHAR(20) NOT NULL,
    note TEXT,
    attachment_ref TEXT,
    attachment_name VARCHAR(160),
    -- PENDING, APPROVED, DECLINED, CANCELLED (explanations are saved as APPROVED)
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
    decided_by UUID,
    decided_by_name VARCHAR(150),
    decided_at TIMESTAMP,
    decision_note TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_leave_requests_student ON leave_requests(student_id, from_date);
CREATE INDEX IF NOT EXISTS idx_leave_requests_school_status ON leave_requests(school_id, status);
