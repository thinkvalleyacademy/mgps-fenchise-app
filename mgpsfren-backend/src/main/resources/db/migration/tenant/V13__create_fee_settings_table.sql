-- Fee settings are read per school inside the school's own (tenant) database,
-- but the table was only ever created by the master-side V19, so the Fee
-- Management screen failed with "Failed to load fee settings" in every school.
CREATE TABLE IF NOT EXISTS fee_settings (
    id UUID PRIMARY KEY,
    school_id UUID UNIQUE NOT NULL,
    yearly_discount_percent DECIMAL(5, 2) NOT NULL DEFAULT 5.00,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
