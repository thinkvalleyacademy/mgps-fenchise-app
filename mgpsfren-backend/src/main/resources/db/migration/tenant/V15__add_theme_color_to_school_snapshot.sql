-- Per-school brand colour (#RRGGBB), copied from the master schools table.
ALTER TABLE tenant_school_snapshot ADD COLUMN IF NOT EXISTS theme_color VARCHAR(7);
