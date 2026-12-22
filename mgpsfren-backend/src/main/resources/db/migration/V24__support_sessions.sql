-- #40: head office's read-only support view of a branch. Every session has a reason and is kept.
CREATE TABLE IF NOT EXISTS support_sessions (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    school_name VARCHAR(200),
    user_id UUID NOT NULL,
    user_email VARCHAR(150) NOT NULL,
    user_name VARCHAR(150),
    reason VARCHAR(500) NOT NULL,
    minutes INTEGER NOT NULL,
    started_at TIMESTAMP NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    ended_at TIMESTAMP,
    end_reason VARCHAR(20),
    requests INTEGER NOT NULL DEFAULT 0,
    blocked_writes INTEGER NOT NULL DEFAULT 0,
    last_seen_at TIMESTAMP,
    last_path VARCHAR(200),
    ip VARCHAR(64),
    user_agent VARCHAR(200)
);
CREATE INDEX IF NOT EXISTS ix_support_sessions_school ON support_sessions (school_id, started_at);
CREATE INDEX IF NOT EXISTS ix_support_sessions_user ON support_sessions (user_id, started_at);
