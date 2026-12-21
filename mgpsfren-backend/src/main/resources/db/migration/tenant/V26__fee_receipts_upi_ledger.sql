-- #25 Fees: numbered receipts, UPI payments reported by parents, part payments, reversals,
-- sibling discount and the day book.

-- School payment settings: the school's own UPI details (no gateway), receipt series, sibling rule.
ALTER TABLE fee_settings ADD COLUMN IF NOT EXISTS upi_id VARCHAR(100);
ALTER TABLE fee_settings ADD COLUMN IF NOT EXISTS upi_payee_name VARCHAR(100);
ALTER TABLE fee_settings ADD COLUMN IF NOT EXISTS upi_qr_ref VARCHAR(255);
ALTER TABLE fee_settings ADD COLUMN IF NOT EXISTS payment_note VARCHAR(500);
ALTER TABLE fee_settings ADD COLUMN IF NOT EXISTS receipt_prefix VARCHAR(12) NOT NULL DEFAULT 'RCPT';
ALTER TABLE fee_settings ADD COLUMN IF NOT EXISTS sibling_discount_percent NUMERIC(5,2) NOT NULL DEFAULT 0;

-- One receipt per collection; its fee lines are the fee_payments rows that point to it.
CREATE TABLE IF NOT EXISTS fee_receipts (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    student_id UUID NOT NULL,
    receipt_number VARCHAR(50) NOT NULL UNIQUE,
    receipt_date TIMESTAMP NOT NULL,
    total NUMERIC(12,2) NOT NULL,
    payment_mode VARCHAR(50),
    transaction_id VARCHAR(100),
    remarks TEXT,
    source VARCHAR(20) NOT NULL DEFAULT 'OFFICE',
    claim_id UUID,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    reversed_at TIMESTAMP,
    reversed_by UUID,
    reversal_reason VARCHAR(500),
    refund_mode VARCHAR(50),
    created_by UUID,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_fee_receipts_student ON fee_receipts(student_id, receipt_date DESC);
CREATE INDEX IF NOT EXISTS idx_fee_receipts_school_date ON fee_receipts(school_id, receipt_date);

-- Several fee lines now share one receipt number.
DO $$
DECLARE c RECORD;
BEGIN
    FOR c IN SELECT con.conname FROM pg_constraint con
             JOIN pg_class t ON t.oid = con.conrelid
             JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY (con.conkey)
             WHERE t.relname = 'fee_payments' AND con.contype = 'u' AND a.attname = 'receipt_number'
               AND t.relnamespace = current_schema()::regnamespace
    LOOP
        EXECUTE 'ALTER TABLE fee_payments DROP CONSTRAINT ' || quote_ident(c.conname);
    END LOOP;
    FOR c IN SELECT i.relname FROM pg_index x
             JOIN pg_class i ON i.oid = x.indexrelid
             JOIN pg_class t ON t.oid = x.indrelid
             JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY (x.indkey)
             WHERE t.relname = 'fee_payments' AND x.indisunique AND NOT x.indisprimary AND a.attname = 'receipt_number'
               AND t.relnamespace = current_schema()::regnamespace
    LOOP
        EXECUTE 'DROP INDEX IF EXISTS ' || quote_ident(c.relname);
    END LOOP;
END $$;
ALTER TABLE fee_payments ADD COLUMN IF NOT EXISTS receipt_id UUID;
ALTER TABLE fee_payments ADD COLUMN IF NOT EXISTS reversed BOOLEAN NOT NULL DEFAULT FALSE;
-- Discount given with this line (the yearly-payment discount), taken back if the receipt is reversed.
ALTER TABLE fee_payments ADD COLUMN IF NOT EXISTS discount_given NUMERIC(12,2) NOT NULL DEFAULT 0;
CREATE INDEX IF NOT EXISTS idx_fee_payments_receipt ON fee_payments(receipt_id);

-- Every earlier payment becomes a receipt of its own, keeping its number.
INSERT INTO fee_receipts (id, school_id, student_id, receipt_number, receipt_date, total, payment_mode, transaction_id, remarks, source, created_by, created_at)
SELECT gen_random_uuid(), p.school_id, f.student_id,
       COALESCE(p.receipt_number, 'REC-' || substr(p.id::text, 1, 8)),
       p.payment_date, p.amount_paid, p.payment_mode, p.transaction_id, p.remarks, 'OFFICE', p.processed_by, COALESCE(p.created_at, p.payment_date)
FROM fee_payments p JOIN student_fees f ON f.id = p.student_fee_id
WHERE p.receipt_id IS NULL
ON CONFLICT (receipt_number) DO NOTHING;
UPDATE fee_payments p SET receipt_id = r.id,
       receipt_number = r.receipt_number
FROM fee_receipts r
WHERE p.receipt_id IS NULL AND r.school_id = p.school_id
  AND r.receipt_number = COALESCE(p.receipt_number, 'REC-' || substr(p.id::text, 1, 8));

-- Next number per school and financial year (April to March), e.g. RCPT/2026-27/00001.
CREATE TABLE IF NOT EXISTS fee_receipt_series (
    school_id UUID NOT NULL,
    series VARCHAR(20) NOT NULL,
    next_value INTEGER NOT NULL DEFAULT 1,
    PRIMARY KEY (school_id, series)
);

-- A parent's report of a UPI payment, waiting for the office to match it with the bank.
CREATE TABLE IF NOT EXISTS fee_payment_claims (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL,
    student_id UUID NOT NULL,
    parent_user_id UUID NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    transaction_ref VARCHAR(40) NOT NULL,
    paid_on DATE NOT NULL,
    note VARCHAR(500),
    proof_ref VARCHAR(255),
    status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED',
    receipt_id UUID,
    reviewed_by UUID,
    reviewed_at TIMESTAMP,
    review_note VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_fee_claims_school_status ON fee_payment_claims(school_id, status, created_at);
CREATE INDEX IF NOT EXISTS idx_fee_claims_student ON fee_payment_claims(student_id, created_at DESC);
-- The same UPI reference can't be reported twice unless the first was rejected.
CREATE UNIQUE INDEX IF NOT EXISTS ux_fee_claims_ref ON fee_payment_claims(school_id, upper(transaction_ref)) WHERE status <> 'REJECTED';

-- The day's count at closing: what the receipts say against what was counted.
CREATE TABLE IF NOT EXISTS fee_daybook_closings (
    school_id UUID NOT NULL,
    day DATE NOT NULL,
    cash_expected NUMERIC(12,2) NOT NULL,
    cash_counted NUMERIC(12,2) NOT NULL,
    upi_expected NUMERIC(12,2) NOT NULL,
    other_expected NUMERIC(12,2) NOT NULL,
    upi_matched BOOLEAN NOT NULL DEFAULT FALSE,
    note VARCHAR(500),
    closed_by UUID,
    closed_by_name VARCHAR(160),
    closed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (school_id, day)
);
