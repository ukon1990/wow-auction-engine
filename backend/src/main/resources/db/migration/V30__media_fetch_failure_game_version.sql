-- The media backfill now repairs every game version; recipe and profession ids repeat across versions.
ALTER TABLE blizzard_media_fetch_failure
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (entity_kind, entity_id, game_version_id),
    ADD CONSTRAINT fk_blizzard_media_fetch_failure_game_version
        FOREIGN KEY (game_version_id) REFERENCES game_version (id);
