-- V24: two-way communication (#24).
-- Notices gain a Hindi version, an attachment, scheduling, pin and archive; every inbox copy
-- points back at its notice (so the board shows read status and the inbox no longer repeats
-- notices) and may carry a link to act on. Parents ask the school questions in threads.

ALTER TABLE announcements ADD COLUMN IF NOT EXISTS title_hi VARCHAR(255);
ALTER TABLE announcements ADD COLUMN IF NOT EXISTS body_hi TEXT;
ALTER TABLE announcements ADD COLUMN IF NOT EXISTS pinned BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE announcements ADD COLUMN IF NOT EXISTS archived BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE announcements ADD COLUMN IF NOT EXISTS publish_at TIMESTAMP;
ALTER TABLE announcements ADD COLUMN IF NOT EXISTS published BOOLEAN NOT NULL DEFAULT true;
ALTER TABLE announcements ADD COLUMN IF NOT EXISTS attachment_ref VARCHAR(255);
ALTER TABLE announcements ADD COLUMN IF NOT EXISTS attachment_name VARCHAR(255);
ALTER TABLE announcements ADD COLUMN IF NOT EXISTS edited_at TIMESTAMP;
CREATE INDEX IF NOT EXISTS idx_announcements_unpublished ON announcements(publish_at) WHERE published = false;

ALTER TABLE notifications ADD COLUMN IF NOT EXISTS link VARCHAR(255);
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS announcement_id UUID;
CREATE INDEX IF NOT EXISTS idx_notifications_announcement ON notifications(announcement_id);

-- Tie existing notice copies to their notice (same school and title, sent within a minute of posting).
UPDATE notifications n SET announcement_id = a.id
FROM announcements a
WHERE n.category = 'ANNOUNCEMENT' AND n.announcement_id IS NULL
  AND n.school_id = a.school_id AND n.title = a.title
  AND n.created_at BETWEEN a.created_at - INTERVAL '1 minute' AND a.created_at + INTERVAL '1 minute';
-- Copies of notices that were deleted earlier can no longer be opened: count them as read.
UPDATE notifications SET is_read = true WHERE category = 'ANNOUNCEMENT' AND announcement_id IS NULL AND is_read = false;

CREATE TABLE IF NOT EXISTS message_templates (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    name VARCHAR(120) NOT NULL,
    title VARCHAR(255) NOT NULL,
    body TEXT NOT NULL,
    title_hi VARCHAR(255),
    body_hi TEXT,
    created_by UUID,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_message_templates_school ON message_templates(school_id);

CREATE TABLE IF NOT EXISTS parent_queries (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    student_id UUID NOT NULL,
    class_id UUID,
    parent_user_id UUID NOT NULL,
    category VARCHAR(30) NOT NULL,
    subject VARCHAR(200) NOT NULL,
    status VARCHAR(20) NOT NULL,
    assigned_to UUID,
    parent_unread BOOLEAN NOT NULL DEFAULT false,
    school_unread BOOLEAN NOT NULL DEFAULT true,
    last_message_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resolved_at TIMESTAMP,
    resolved_by UUID,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_parent_queries_school ON parent_queries(school_id, status, last_message_at DESC);
CREATE INDEX IF NOT EXISTS idx_parent_queries_parent ON parent_queries(parent_user_id, last_message_at DESC);

CREATE TABLE IF NOT EXISTS query_messages (
    id UUID PRIMARY KEY,
    query_id UUID NOT NULL REFERENCES parent_queries(id) ON DELETE CASCADE,
    author_user_id UUID,
    author_name VARCHAR(160),
    from_school BOOLEAN NOT NULL,
    body TEXT NOT NULL,
    attachment_ref VARCHAR(255),
    attachment_name VARCHAR(255),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_query_messages_query ON query_messages(query_id, created_at);
