-- NPC portraits from Blizzard's creature media (creature → first display → "zoom" asset), copied to S3 by the
-- background media backfill for NPCs in contributed data. New table only, so the previous app version keeps working.
-- Failed lookups are tracked in blizzard_media_fetch_failure (entity_kind NPC_PORTRAIT).
CREATE TABLE npc_portrait (
    npc_id INT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    media_url VARCHAR(512) NOT NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (npc_id, game_version_id),
    CONSTRAINT fk_npc_portrait_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
