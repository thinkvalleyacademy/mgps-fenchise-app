-- V7__create_curriculum_tables.sql
-- Daily class-wise curriculum (Academic Planner).
--
-- curriculum_weeks         one row per teaching week of an academic year; theme is shared by every class
-- curriculum_class_weeks   per class: that week's learning outcome and assessment checklist
-- curriculum_day_plans     per class per weekday: the day's plan, completion status
-- curriculum_periods       the periods (P1..Pn) inside a day plan
--
-- Rows are seeded from the built-in MGPS curriculum library and then edited per school.
-- A day plan marked customized is never overwritten by a later library sync.

CREATE TABLE IF NOT EXISTS curriculum_weeks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    academic_year_id UUID NOT NULL,
    week_no INTEGER NOT NULL,
    month_name VARCHAR(20) NOT NULL,
    start_date DATE NOT NULL,
    theme VARCHAR(150) NOT NULL,
    title VARCHAR(200),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    CONSTRAINT uq_curriculum_week UNIQUE (academic_year_id, week_no)
);

CREATE INDEX IF NOT EXISTS idx_curriculum_weeks_year ON curriculum_weeks(school_id, academic_year_id, start_date);

CREATE TABLE IF NOT EXISTS curriculum_class_weeks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    week_id UUID NOT NULL REFERENCES curriculum_weeks(id) ON DELETE CASCADE,
    class_id UUID NOT NULL,
    track VARCHAR(30) NOT NULL,
    learning_outcome TEXT,
    assessment_checklist TEXT,
    class_note TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    CONSTRAINT uq_curriculum_class_week UNIQUE (week_id, class_id)
);

CREATE INDEX IF NOT EXISTS idx_curriculum_class_weeks_class ON curriculum_class_weeks(class_id);

CREATE TABLE IF NOT EXISTS curriculum_day_plans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    class_week_id UUID NOT NULL REFERENCES curriculum_class_weeks(id) ON DELETE CASCADE,
    class_id UUID NOT NULL,
    day_of_week VARCHAR(10) NOT NULL,
    plan_date DATE NOT NULL,
    title VARCHAR(200),
    home_connection TEXT,
    teacher_note TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'PLANNED',
    customized BOOLEAN NOT NULL DEFAULT false,
    completed_by UUID,
    completed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    CONSTRAINT uq_curriculum_day_plan UNIQUE (class_week_id, day_of_week)
);

CREATE INDEX IF NOT EXISTS idx_curriculum_day_plans_class_date ON curriculum_day_plans(class_id, plan_date);

CREATE TABLE IF NOT EXISTS curriculum_periods (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    day_plan_id UUID NOT NULL REFERENCES curriculum_day_plans(id) ON DELETE CASCADE,
    period_no INTEGER NOT NULL,
    subject VARCHAR(60) NOT NULL,
    learning_domain VARCHAR(60),
    topic VARCHAR(200) NOT NULL,
    objective TEXT,
    materials TEXT,
    activity_steps TEXT,
    assessment TEXT,
    video_url VARCHAR(500),
    duration_minutes INTEGER,
    done BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    CONSTRAINT uq_curriculum_period UNIQUE (day_plan_id, period_no)
);
