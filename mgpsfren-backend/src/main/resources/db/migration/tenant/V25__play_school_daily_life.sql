-- V25: play-school daily life (#28).
-- A diary per child per day (mood, meals, nap, health, a note and an optional photo),
-- class updates with photos, homework, and a record of who collected each child.

CREATE TABLE IF NOT EXISTS daily_diary (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    student_id UUID NOT NULL,
    class_id UUID,
    diary_date DATE NOT NULL,
    mood VARCHAR(20),
    breakfast VARCHAR(10),
    lunch VARCHAR(10),
    snack VARCHAR(10),
    nap_from TIME,
    nap_to TIME,
    nap_note VARCHAR(200),
    temperature NUMERIC(4,1),
    medicine VARCHAR(300),
    health_note VARCHAR(500),
    teacher_note TEXT,
    photo_ref VARCHAR(255),
    created_by UUID,
    updated_by UUID,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    CONSTRAINT uq_daily_diary_child_day UNIQUE (student_id, diary_date)
);
CREATE INDEX IF NOT EXISTS idx_daily_diary_class_day ON daily_diary(class_id, diary_date);

CREATE TABLE IF NOT EXISTS class_updates (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    class_id UUID NOT NULL,
    update_date DATE NOT NULL,
    title VARCHAR(200) NOT NULL,
    body TEXT,
    created_by UUID,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_class_updates_class ON class_updates(class_id, update_date DESC);

CREATE TABLE IF NOT EXISTS class_update_photos (
    id UUID PRIMARY KEY,
    update_id UUID NOT NULL REFERENCES class_updates(id) ON DELETE CASCADE,
    file_ref VARCHAR(255) NOT NULL,
    position INT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_class_update_photos ON class_update_photos(update_id);

CREATE TABLE IF NOT EXISTS homework (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    class_id UUID NOT NULL,
    title VARCHAR(200) NOT NULL,
    details TEXT,
    assigned_on DATE NOT NULL,
    due_on DATE,
    attachment_ref VARCHAR(255),
    attachment_name VARCHAR(255),
    created_by UUID,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_homework_class ON homework(class_id, assigned_on DESC);

CREATE TABLE IF NOT EXISTS homework_done (
    homework_id UUID NOT NULL REFERENCES homework(id) ON DELETE CASCADE,
    student_id UUID NOT NULL,
    marked_by UUID,
    marked_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (homework_id, student_id)
);

CREATE TABLE IF NOT EXISTS pickup_logs (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    student_id UUID NOT NULL,
    class_id UUID,
    pickup_date DATE NOT NULL,
    picked_at TIMESTAMP NOT NULL,
    collected_by VARCHAR(160) NOT NULL,
    relation VARCHAR(60),
    authorised BOOLEAN NOT NULL,
    note VARCHAR(500),
    recorded_by UUID,
    recorded_by_name VARCHAR(160),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_pickup_logs_day ON pickup_logs(school_id, pickup_date);
CREATE INDEX IF NOT EXISTS idx_pickup_logs_child ON pickup_logs(student_id, pickup_date DESC);

-- Per-school switches; a play school can hide Houses & Departments.
CREATE TABLE IF NOT EXISTS school_options (
    school_id UUID PRIMARY KEY,
    show_houses BOOLEAN NOT NULL DEFAULT true,
    updated_at TIMESTAMP
);
