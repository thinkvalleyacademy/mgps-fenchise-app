-- #41: a notice that came from a head-office circular. Branches can read it but not change it.
ALTER TABLE announcements ADD COLUMN IF NOT EXISTS ho_circular_id UUID;
