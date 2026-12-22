-- #60: the school can keep a week's lesson plan from parents (e.g. while it is being reworked).
ALTER TABLE curriculum_weeks ADD COLUMN IF NOT EXISTS hidden_from_parents BOOLEAN NOT NULL DEFAULT FALSE;
