-- Contributed Tradewright game data, shared by all users. New tables only, so the previous app version keeps working.
-- Every row belongs to one collector (withdraw and block delete by collector_id) and one game version, which is part
-- of every key so retail and Forever never mix. import_id is the import that owns the row: deleting that
-- import deletes the row. Rows written while uploading keep their import_id; completing an import moves the owner's
-- rows from older complete contributing imports to it, and deleting one hands them to the newest remaining one.
-- Rows are kept per collector; aggregates are computed when read.
-- Counts (loot, salvage) are per collector and epoch (the addon's 1-based epoch index; the last one is still open)
-- and keep the larger value on re-upload, never added.
-- seen_at is unix seconds, ts_ms unix milliseconds, x and y are 0..1 positions on the addon's uiMapID.

CREATE TABLE contrib_npc (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    npc_id INT NOT NULL,
    name VARCHAR(128) DEFAULT NULL,
    faction VARCHAR(16) DEFAULT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, npc_id),
    KEY idx_contrib_npc_npc (game_version_id, npc_id),
    CONSTRAINT fk_contrib_npc_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_npc_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_npc_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE contrib_object (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    object_id INT NOT NULL,
    name VARCHAR(128) DEFAULT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, object_id),
    KEY idx_contrib_object_object (game_version_id, object_id),
    CONSTRAINT fk_contrib_object_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_object_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_object_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Where an NPC (kind 'npc') or object (kind 'object') was seen; ref_id is its id.
CREATE TABLE contrib_place (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    kind VARCHAR(8) NOT NULL,
    ref_id INT NOT NULL,
    map_id INT NOT NULL,
    x DECIMAL(7, 6) NOT NULL,
    y DECIMAL(7, 6) NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, kind, ref_id, map_id, x, y),
    KEY idx_contrib_place_ref (game_version_id, kind, ref_id),
    KEY idx_contrib_place_map (game_version_id, map_id),
    CONSTRAINT fk_contrib_place_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_place_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_place_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE,
    CONSTRAINT chk_contrib_place_kind CHECK (kind IN ('npc', 'object'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Facts: the collector's newest sighting wins.
CREATE TABLE contrib_vendor_item (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    npc_id INT NOT NULL,
    item_id INT NOT NULL,
    price DECIMAL(20, 4) NOT NULL,
    limited INT DEFAULT NULL,
    seen_at BIGINT NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, npc_id, item_id),
    KEY idx_contrib_vendor_item_item (game_version_id, item_id),
    KEY idx_contrib_vendor_item_npc (game_version_id, npc_id),
    CONSTRAINT fk_contrib_vendor_item_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_vendor_item_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_vendor_item_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE contrib_trainer (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    npc_id INT NOT NULL,
    skill_line_id INT NOT NULL,
    service VARCHAR(128) NOT NULL,
    kind VARCHAR(8) NOT NULL,
    skill_required INT DEFAULT NULL,
    cost BIGINT DEFAULT NULL,
    seen_at BIGINT NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, npc_id, skill_line_id, service, kind),
    KEY idx_contrib_trainer_npc (game_version_id, npc_id),
    KEY idx_contrib_trainer_skill_line (game_version_id, skill_line_id),
    CONSTRAINT fk_contrib_trainer_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_trainer_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_trainer_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE,
    CONSTRAINT chk_contrib_trainer_kind CHECK (kind IN ('taught', 'rank'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- The item that teaches a recipe, by recipe name as the addon saw it.
CREATE TABLE contrib_recipe_item (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    recipe_name VARCHAR(128) NOT NULL,
    item_id INT NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, recipe_name, item_id),
    KEY idx_contrib_recipe_item_item (game_version_id, item_id),
    CONSTRAINT fk_contrib_recipe_item_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_recipe_item_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_recipe_item_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Loot opened from a source (kill, gather, pickpocket, object, fishing) per collector and epoch.
CREATE TABLE contrib_loot_source (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    epoch INT NOT NULL,
    source_kind VARCHAR(16) NOT NULL,
    source_id INT NOT NULL,
    opened INT NOT NULL,
    coin BIGINT DEFAULT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, epoch, source_kind, source_id),
    KEY idx_contrib_loot_source_source (game_version_id, source_kind, source_id),
    CONSTRAINT fk_contrib_loot_source_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_loot_source_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_loot_source_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE,
    CONSTRAINT chk_contrib_loot_source_source_kind CHECK (source_kind IN ('kill', 'gather', 'pickpocket', 'object', 'fishing'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE contrib_loot_item (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    epoch INT NOT NULL,
    source_kind VARCHAR(16) NOT NULL,
    source_id INT NOT NULL,
    item_id INT NOT NULL,
    held INT NOT NULL,
    amount INT NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, epoch, source_kind, source_id, item_id),
    KEY idx_contrib_loot_item_item (game_version_id, item_id),
    KEY idx_contrib_loot_item_source (game_version_id, source_kind, source_id),
    CONSTRAINT fk_contrib_loot_item_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_loot_item_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_loot_item_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE,
    CONSTRAINT chk_contrib_loot_item_source_kind CHECK (source_kind IN ('kill', 'gather', 'pickpocket', 'object', 'fishing'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Salvage (prospecting, milling, disenchanting) per yield key ("p:<ore>", "m:<herb>", "d:...") and epoch.
CREATE TABLE contrib_salvage (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    epoch INT NOT NULL,
    yield_key VARCHAR(48) NOT NULL,
    casts INT NOT NULL,
    inputs INT DEFAULT NULL,
    single INT DEFAULT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, epoch, yield_key),
    KEY idx_contrib_salvage_key (game_version_id, yield_key),
    CONSTRAINT fk_contrib_salvage_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_salvage_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_salvage_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE contrib_salvage_item (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    epoch INT NOT NULL,
    yield_key VARCHAR(48) NOT NULL,
    item_id INT NOT NULL,
    amount INT NOT NULL,
    hits INT DEFAULT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, epoch, yield_key, item_id),
    KEY idx_contrib_salvage_item_item (game_version_id, item_id),
    KEY idx_contrib_salvage_item_key (game_version_id, yield_key),
    CONSTRAINT fk_contrib_salvage_item_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_salvage_item_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_salvage_item_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Auction outcomes without character, realm or buyer. seq numbers identical sales within one upload (as in
-- addon_ledger_event), so real repeats are kept and a re-upload matches the same rows.
CREATE TABLE contrib_sale (
    id BIGINT NOT NULL AUTO_INCREMENT,
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    ts_ms BIGINT NOT NULL,
    item_id INT NOT NULL,
    kind VARCHAR(8) NOT NULL,
    quantity INT NOT NULL,
    unit_copper BIGINT DEFAULT NULL,
    seq INT NOT NULL,
    unit_copper_key BIGINT AS (COALESCE(unit_copper, -1)) STORED,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_contrib_sale_natural (collector_id, game_version_id, ts_ms, item_id, kind, quantity, unit_copper_key, seq),
    KEY idx_contrib_sale_item (game_version_id, item_id, ts_ms),
    CONSTRAINT fk_contrib_sale_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_sale_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_sale_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE,
    CONSTRAINT chk_contrib_sale_kind CHECK (kind IN ('sell', 'expired', 'cancel'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
