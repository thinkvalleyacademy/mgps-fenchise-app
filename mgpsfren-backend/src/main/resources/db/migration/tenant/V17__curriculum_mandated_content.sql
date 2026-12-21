-- V17__curriculum_mandated_content.sql
-- Head office curriculum is mandated: periods copied from a head-office release (or the built-in
-- library) are marked source = 'HO' and can't be edited or deleted at the branch. Periods a school
-- or teacher adds themselves are 'LOCAL'.
--
-- curriculum_release_applied records each time a head-office release (version >= 1) or the
-- built-in library (version 0) was copied into this school's year, for head-office compliance.

ALTER TABLE curriculum_periods ADD COLUMN IF NOT EXISTS source VARCHAR(10) NOT NULL DEFAULT 'HO';

CREATE TABLE IF NOT EXISTS curriculum_release_applied (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    version INTEGER NOT NULL,
    academic_year_id UUID NOT NULL,
    applied_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    applied_by UUID,
    days_updated INTEGER NOT NULL DEFAULT 0,
    days_kept INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_curriculum_release_applied_year ON curriculum_release_applied(academic_year_id, applied_at DESC);
