-- V18__school_calendar.sql
-- One holiday/term calendar per school. It decides which days the school is closed, and every
-- screen that deals with days (student and staff attendance, curriculum, the parent view) uses it.
--
-- school_calendar_events    holidays and breaks (school closed) and terms (labels, school open)
-- school_calendar_settings  the weekly days off (Sunday by default)

CREATE TABLE IF NOT EXISTS school_calendar_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    school_id UUID NOT NULL,
    kind VARCHAR(20) NOT NULL,
    title VARCHAR(150) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    created_by UUID,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    CONSTRAINT ck_school_calendar_dates CHECK (end_date >= start_date)
);

CREATE INDEX IF NOT EXISTS idx_school_calendar_events_dates ON school_calendar_events(school_id, start_date, end_date);

CREATE TABLE IF NOT EXISTS school_calendar_settings (
    school_id UUID PRIMARY KEY,
    weekly_off VARCHAR(80) NOT NULL DEFAULT 'SUNDAY',
    updated_at TIMESTAMP
);
