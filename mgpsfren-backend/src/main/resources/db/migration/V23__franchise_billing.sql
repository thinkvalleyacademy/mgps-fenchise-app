-- #39: franchise billing. Payments are recorded by hand with their transaction numbers; no gateway.
ALTER TABLE subscription_plans ADD COLUMN IF NOT EXISTS billing_cycle VARCHAR(20);
ALTER TABLE subscription_plans ADD COLUMN IF NOT EXISTS trial_days INTEGER;
ALTER TABLE subscription_plans ADD COLUMN IF NOT EXISTS gst_rate NUMERIC(5,2);
ALTER TABLE subscription_plans ADD COLUMN IF NOT EXISTS modules TEXT;

CREATE TABLE IF NOT EXISTS branch_subscriptions (
    id UUID PRIMARY KEY,
    school_id UUID NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL,
    billing_cycle VARCHAR(20) NOT NULL,
    trial_ends_on DATE,
    current_period_start DATE,
    current_period_end DATE,
    invoiced_through DATE,
    notes VARCHAR(300),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS billing_invoices (
    id UUID PRIMARY KEY,
    number VARCHAR(30) NOT NULL UNIQUE,
    school_id UUID NOT NULL,
    school_name VARCHAR(200) NOT NULL,
    school_gstin VARCHAR(15),
    school_address VARCHAR(400),
    plan_name VARCHAR(100) NOT NULL,
    billing_cycle VARCHAR(20) NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    issued_on DATE NOT NULL,
    due_on DATE NOT NULL,
    taxable NUMERIC(12,2) NOT NULL,
    gst_rate NUMERIC(5,2) NOT NULL,
    cgst NUMERIC(12,2) NOT NULL,
    sgst NUMERIC(12,2) NOT NULL,
    igst NUMERIC(12,2) NOT NULL,
    total NUMERIC(12,2) NOT NULL,
    paid NUMERIC(12,2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    void_reason VARCHAR(300),
    reminder_stage INTEGER NOT NULL DEFAULT 0,
    created_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_billing_invoices_school ON billing_invoices (school_id, issued_on);

CREATE TABLE IF NOT EXISTS billing_payments (
    id UUID PRIMARY KEY,
    invoice_id UUID NOT NULL REFERENCES billing_invoices (id),
    school_id UUID NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    paid_on DATE NOT NULL,
    method VARCHAR(20) NOT NULL,
    reference VARCHAR(40),
    note VARCHAR(300),
    recorded_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_billing_payments_invoice ON billing_payments (invoice_id);
