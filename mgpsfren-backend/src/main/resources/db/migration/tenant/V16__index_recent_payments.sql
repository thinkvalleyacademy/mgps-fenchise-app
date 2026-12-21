-- Recent payments are read newest-first per school (fee overview); index that order.
CREATE INDEX IF NOT EXISTS idx_fee_payments_school_created ON fee_payments(school_id, created_at DESC);
