-- The device (desktop app) an addon import came from, for two-way sync between devices. Nullable, so imports of
-- browsers and of the previous app version keep working.
ALTER TABLE addon_import
    ADD COLUMN device_id VARCHAR(64) NULL,
    ADD COLUMN device_name VARCHAR(64) NULL;
