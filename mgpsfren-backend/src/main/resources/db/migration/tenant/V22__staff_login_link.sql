-- V22__staff_login_link.sql
-- A staff record can be linked to a portal login explicitly (when their login email differs
-- from the email on the staff record). Without a link, the login with the same email is used.
ALTER TABLE staff_details ADD COLUMN IF NOT EXISTS user_id UUID;
