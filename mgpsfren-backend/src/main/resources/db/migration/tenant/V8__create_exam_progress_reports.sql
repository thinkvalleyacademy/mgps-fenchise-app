-- V8__create_exam_progress_reports.sql
-- Descriptive progress reports for an exam (term), alongside marks.
-- Preschool classes (Play, Nursery, LKG, UKG) are assessed mainly by skill
-- area ratings and teacher remarks rather than numeric marks.

CREATE TABLE IF NOT EXISTS exam_progress_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    exam_id UUID NOT NULL REFERENCES exams(id) ON DELETE CASCADE,
    student_id UUID NOT NULL,
    overall_remarks TEXT,
    entered_by UUID,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    CONSTRAINT uq_exam_progress_report UNIQUE (exam_id, student_id)
);

CREATE INDEX IF NOT EXISTS idx_exam_progress_reports_exam_id ON exam_progress_reports(exam_id);
CREATE INDEX IF NOT EXISTS idx_exam_progress_reports_student_id ON exam_progress_reports(student_id);

CREATE TABLE IF NOT EXISTS exam_skill_ratings (
    report_id UUID NOT NULL REFERENCES exam_progress_reports(id) ON DELETE CASCADE,
    skill_area VARCHAR(100) NOT NULL,
    rating VARCHAR(30) NOT NULL,
    comment TEXT,
    sort_order INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (report_id, skill_area)
);
