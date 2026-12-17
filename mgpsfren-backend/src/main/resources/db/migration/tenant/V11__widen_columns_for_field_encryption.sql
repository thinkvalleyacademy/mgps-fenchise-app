-- Encrypted values (base64(iv + ciphertext), see EncryptedStringConverter) are
-- much longer than the plain text they replace. The master-side V20 widened
-- these columns, but students / staff / tenant users live in the tenant
-- databases, which still had VARCHAR(20) phones: creating any user, student or
-- staff member with a phone number failed with "value too long".

ALTER TABLE app_users ALTER COLUMN phone TYPE TEXT;

ALTER TABLE students ALTER COLUMN email TYPE TEXT;
ALTER TABLE students ALTER COLUMN phone TYPE TEXT;
ALTER TABLE students ALTER COLUMN parent_name TYPE TEXT;
ALTER TABLE students ALTER COLUMN parent_phone TYPE TEXT;

ALTER TABLE staff_members ALTER COLUMN email TYPE TEXT;
ALTER TABLE staff_members ALTER COLUMN phone TYPE TEXT;
ALTER TABLE staff_members ALTER COLUMN payroll_account_reference TYPE TEXT;

ALTER TABLE tenant_school_snapshot ALTER COLUMN admin_phone TYPE TEXT;
