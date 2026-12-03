-- Patch-aware contributed data (#149). A new table and nullable columns only, so the previous app version keeps working.
-- The game build each collector's epoch was counted in (TradewrightSourcesDB.epochBuilds and builds): build is the
-- build number, version the patch (major.minor.patch). Epochs without a row have an unknown build. Owned by import_id
-- like the other contrib_ tables; created_at is when the server first heard of the epoch, so the first row of a
-- version marks when that patch started for contributed sales (which have no epoch).
CREATE TABLE contrib_epoch_build (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    epoch INT NOT NULL,
    build INT NOT NULL,
    version VARCHAR(16) NOT NULL,
    import_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (collector_id, game_version_id, epoch),
    KEY idx_contrib_epoch_build_build (game_version_id, build),
    KEY idx_contrib_epoch_build_version (game_version_id, version, created_at),
    CONSTRAINT fk_contrib_epoch_build_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_epoch_build_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_epoch_build_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Which patches a stored community statistic comes from: build_scope current, mixed or olderOnly (NULL while no build
-- is known for the game version) and build, the patch label (see ContribBuildScope.kt).
ALTER TABLE contrib_salvage_stat ADD COLUMN build_scope VARCHAR(10) NULL, ADD COLUMN build VARCHAR(16) NULL;
ALTER TABLE contrib_sale_stat ADD COLUMN build_scope VARCHAR(10) NULL, ADD COLUMN build VARCHAR(16) NULL;
