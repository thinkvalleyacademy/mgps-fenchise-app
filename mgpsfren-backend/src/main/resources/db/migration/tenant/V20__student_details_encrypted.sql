-- V20__student_details_encrypted.sql
-- Guardian phones, names and health notes in student_details are encrypted at rest like the
-- rest of a child's personal data. Blood group is health data too, so it needs room for the
-- encrypted value. Phones are encrypted with a random IV, so an index on parent_phone can
-- never be used for matching: drop it.
ALTER TABLE student_details ALTER COLUMN blood_group TYPE TEXT;
DROP INDEX IF EXISTS idx_students_parent_phone;
