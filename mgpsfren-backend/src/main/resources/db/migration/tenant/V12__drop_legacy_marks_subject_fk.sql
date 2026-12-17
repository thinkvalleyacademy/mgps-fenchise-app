-- V1 created marks.subject_id REFERENCES subjects(id), a legacy table the app
-- never writes to: subjects live in academic_subjects. Every mark entry
-- therefore failed with a foreign-key violation. exam_schedules.subject_id
-- (V5) carries no FK either; the subject is validated by the service layer.
ALTER TABLE marks DROP CONSTRAINT IF EXISTS marks_subject_id_fkey;
