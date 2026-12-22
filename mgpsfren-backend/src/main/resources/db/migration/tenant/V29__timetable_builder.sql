-- #59: period-grid timetable. One bell schedule per school and session, a lesson per section/day/period,
-- and dated substitutions. Uploaded timetable files stay as reference documents.
CREATE TABLE IF NOT EXISTS timetable_settings (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    working_days VARCHAR(20) NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT ux_timetable_settings UNIQUE (school_id, academic_year_id)
);

CREATE TABLE IF NOT EXISTS timetable_slots (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    position INTEGER NOT NULL,
    label VARCHAR(30) NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    kind VARCHAR(10) NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_timetable_slots_year ON timetable_slots (school_id, academic_year_id, position);

CREATE TABLE IF NOT EXISTS timetable_lessons (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    section_id UUID NOT NULL,
    day_of_week INTEGER NOT NULL,
    slot_id UUID NOT NULL REFERENCES timetable_slots (id),
    activity VARCHAR(80) NOT NULL,
    subject_id UUID,
    teacher_user_id UUID,
    room VARCHAR(40),
    notes VARCHAR(200),
    updated_by VARCHAR(150),
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT ux_timetable_lesson_cell UNIQUE (section_id, day_of_week, slot_id)
);
CREATE INDEX IF NOT EXISTS ix_timetable_lessons_teacher ON timetable_lessons (teacher_user_id, day_of_week, slot_id);

CREATE TABLE IF NOT EXISTS timetable_substitutions (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    lesson_id UUID NOT NULL REFERENCES timetable_lessons (id) ON DELETE CASCADE,
    on_date DATE NOT NULL,
    substitute_user_id UUID NOT NULL,
    reason VARCHAR(200),
    created_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT ux_timetable_substitution UNIQUE (lesson_id, on_date)
);
CREATE INDEX IF NOT EXISTS ix_timetable_substitutions_date ON timetable_substitutions (school_id, on_date);
