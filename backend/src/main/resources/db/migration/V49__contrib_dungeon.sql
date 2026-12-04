-- Dungeon runs from the Tradewright addon (#152): TradewrightSourcesDB.dungeons[epoch][instanceID] = { runs, seen, looted }
-- and instances[instanceID] = name. New tables only, so the previous app version keeps working. Counts are kept per
-- collector and epoch like loot tallies (only growing within an epoch); names as the game client gave them.
CREATE TABLE contrib_dungeon_run (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    epoch INT NOT NULL,
    instance_id INT NOT NULL,
    runs INT NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, epoch, instance_id),
    KEY idx_contrib_dungeon_run_instance (game_version_id, instance_id),
    CONSTRAINT fk_contrib_dungeon_run_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_dungeon_run_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_dungeon_run_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Mobs of an NPC met (seen) and looted in the collector's runs of the epoch; retail hides creatures, so seen may be 0.
CREATE TABLE contrib_dungeon_npc (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    epoch INT NOT NULL,
    instance_id INT NOT NULL,
    npc_id INT NOT NULL,
    seen INT NOT NULL,
    looted INT NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, epoch, instance_id, npc_id),
    KEY idx_contrib_dungeon_npc_instance (game_version_id, instance_id),
    KEY idx_contrib_dungeon_npc_npc (game_version_id, npc_id),
    CONSTRAINT fk_contrib_dungeon_npc_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_dungeon_npc_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_dungeon_npc_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE contrib_instance (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    instance_id INT NOT NULL,
    name VARCHAR(128) DEFAULT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, instance_id),
    KEY idx_contrib_instance_instance (game_version_id, instance_id),
    CONSTRAINT fk_contrib_instance_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_instance_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_instance_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
