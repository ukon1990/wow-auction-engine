-- Names, levels and classification of contributed NPCs the addon could not read (the game hides units inside
-- instances), looked up on Wowhead in the background (gamedata/wowhead/). A new table only, so the previous app version
-- keeps working. name is null for a miss, which is asked again after a while; contributed values always win on read.
CREATE TABLE wowhead_npc (
    game_version_id TINYINT UNSIGNED NOT NULL,
    npc_id INT NOT NULL,
    locale VARCHAR(8) NOT NULL,
    name VARCHAR(128) DEFAULT NULL,
    level_min SMALLINT DEFAULT NULL,
    level_max SMALLINT DEFAULT NULL,
    classification VARCHAR(16) DEFAULT NULL,
    fetched_at DATETIME(6) NOT NULL,
    PRIMARY KEY (game_version_id, npc_id, locale),
    CONSTRAINT fk_wowhead_npc_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
