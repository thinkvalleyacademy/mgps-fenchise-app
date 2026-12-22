-- #63: a branch admin or principal who also runs other branches (dev; prod master is kept by Hibernate).
CREATE TABLE IF NOT EXISTS branch_grants (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    school_id UUID NOT NULL,
    granted_by UUID,
    granted_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_branch_grants UNIQUE (user_id, school_id)
);
CREATE INDEX IF NOT EXISTS ix_branch_grants_user ON branch_grants (user_id);
