-- Contributed recipes as the game client shows them: each collector's newest version per game version and recipe,
-- with the same ownership rules as the other contrib_* tables (V34). payload is the recipe mapped to a recipe override
-- request (NormalizedRecipeOverrideMapper) and payload_hash its SHA-256, so players reporting the same values group
-- together. Differences from the catalogue become admin-reviewed proposals; nothing is applied automatically.
-- seen_at is unix seconds of the upload.
CREATE TABLE contrib_recipe (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    recipe_id INT NOT NULL,
    name VARCHAR(256) NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    payload JSON NOT NULL,
    seen_at BIGINT NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, recipe_id),
    KEY idx_contrib_recipe_recipe (game_version_id, recipe_id, payload_hash),
    CONSTRAINT fk_contrib_recipe_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_recipe_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_recipe_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- A dismissed proposal stays hidden while its most reported version (payload_hash) is unchanged.
CREATE TABLE recipe_proposal_dismissal (
    game_version_id TINYINT UNSIGNED NOT NULL,
    recipe_id INT NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    dismissed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (game_version_id, recipe_id, payload_hash),
    CONSTRAINT fk_recipe_proposal_dismissal_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
