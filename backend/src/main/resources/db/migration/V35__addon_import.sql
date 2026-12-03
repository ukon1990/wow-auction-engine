-- Tradewright addon uploads. New tables only, so the previous app version keeps working.
-- Rows derived from an import reference addon_import with ON DELETE CASCADE: deleting the import deletes them.

-- Anonymous contributor: SHA-256 hex of Tradewright's collectorID, owned by the first account that sent it.
CREATE TABLE addon_collector (
    id BIGINT NOT NULL AUTO_INCREMENT,
    owner_subject VARCHAR(255) NOT NULL,
    hash CHAR(64) NOT NULL,
    blocked BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_addon_collector_hash (hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE addon_import (
    id BIGINT NOT NULL AUTO_INCREMENT,
    owner_subject VARCHAR(255) NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    region VARCHAR(8) NOT NULL,
    addon_version VARCHAR(32) NOT NULL,
    format_versions JSON NOT NULL,
    personal BOOLEAN NOT NULL,
    contribute BOOLEAN NOT NULL,
    collector_id BIGINT DEFAULT NULL,
    status VARCHAR(16) NOT NULL,
    counts JSON NOT NULL DEFAULT '{}',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP NULL DEFAULT NULL,
    PRIMARY KEY (id),
    KEY idx_addon_import_owner_created (owner_subject, created_at),
    CONSTRAINT fk_addon_import_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_addon_import_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id),
    CONSTRAINT chk_addon_import_status CHECK (status IN ('uploading', 'complete', 'replaced'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Personal only. house_id is the connected realm whose prices value the character (synthetic id for Forever).
CREATE TABLE addon_character (
    id BIGINT NOT NULL AUTO_INCREMENT,
    import_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    region VARCHAR(8) NOT NULL,
    realm VARCHAR(64) NOT NULL,
    name VARCHAR(64) NOT NULL,
    faction VARCHAR(16) NOT NULL,
    house_id INT DEFAULT NULL,
    user_character_id BIGINT DEFAULT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_addon_character_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE,
    CONSTRAINT fk_addon_character_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_addon_character_user_character FOREIGN KEY (user_character_id) REFERENCES user_character (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
