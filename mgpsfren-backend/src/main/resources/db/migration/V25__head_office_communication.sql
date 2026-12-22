-- #41: head-office circulars to branches, and branch help requests to head office (dev; prod master is kept by Hibernate).
CREATE TABLE IF NOT EXISTS ho_circulars (
    id UUID PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    title_hi VARCHAR(200),
    body_hi TEXT,
    category VARCHAR(20) NOT NULL,
    audience VARCHAR(20) NOT NULL,
    needs_ack BOOLEAN NOT NULL DEFAULT FALSE,
    created_by UUID NOT NULL,
    created_by_name VARCHAR(150),
    created_at TIMESTAMP NOT NULL
);
CREATE TABLE IF NOT EXISTS ho_circular_branches (
    id UUID PRIMARY KEY,
    circular_id UUID NOT NULL,
    school_id UUID NOT NULL,
    school_name VARCHAR(200),
    announcement_id UUID,
    recipients INTEGER NOT NULL DEFAULT 0,
    delivered_at TIMESTAMP,
    error VARCHAR(300),
    acknowledged_at TIMESTAMP,
    acknowledged_by UUID,
    acknowledged_by_name VARCHAR(150)
);
CREATE INDEX IF NOT EXISTS ix_ho_circular_branches_circular ON ho_circular_branches (circular_id);
CREATE INDEX IF NOT EXISTS ix_ho_circular_branches_school ON ho_circular_branches (school_id);
CREATE TABLE IF NOT EXISTS ho_support_tickets (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    school_name VARCHAR(200),
    subject VARCHAR(200) NOT NULL,
    category VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    raised_by UUID NOT NULL,
    raised_by_name VARCHAR(150),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    closed_at TIMESTAMP
);
CREATE INDEX IF NOT EXISTS ix_ho_support_tickets_school ON ho_support_tickets (school_id);
CREATE INDEX IF NOT EXISTS ix_ho_support_tickets_status ON ho_support_tickets (status);
CREATE TABLE IF NOT EXISTS ho_support_messages (
    id UUID PRIMARY KEY,
    ticket_id UUID NOT NULL,
    from_head_office BOOLEAN NOT NULL,
    author_id UUID NOT NULL,
    author_name VARCHAR(150),
    body TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_ho_support_messages_ticket ON ho_support_messages (ticket_id);
