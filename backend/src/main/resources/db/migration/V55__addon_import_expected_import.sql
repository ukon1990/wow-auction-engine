-- The newest complete personal import the uploading client last synced with (desktop app two-way sync; 0 = none).
-- Completing the import fails with a sync conflict when it is no longer the newest. Nullable: no check for browser
-- uploads and the previous app version.
ALTER TABLE addon_import
    ADD COLUMN expected_import_id BIGINT NULL;
