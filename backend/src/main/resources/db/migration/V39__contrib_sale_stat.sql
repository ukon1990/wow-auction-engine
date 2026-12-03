-- Community sale rate and average sale price per game version and item over the last 30 days, computed from
-- contrib_sale (see ContribSaleStatService) and refreshed when contributions change and nightly. New tables only, so
-- the previous app version keeps working. players (accounts) and posts (auctions) are always filled; sale_rate only when
-- at least wae.addon.min-sale-players players posted the item and avg_sale_price only when that many sold it, so
-- searches join this table without further checks.
-- contrib_sale has no region: the values apply to every region of the game version.
CREATE TABLE contrib_sale_stat (
    game_version_id TINYINT UNSIGNED NOT NULL,
    item_id INT NOT NULL,
    sale_rate DOUBLE DEFAULT NULL,
    avg_sale_price BIGINT DEFAULT NULL,
    players INT NOT NULL,
    posts INT NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (game_version_id, item_id),
    CONSTRAINT fk_contrib_sale_stat_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Per-account addon data settings; no row means the defaults.
CREATE TABLE addon_setting (
    owner_subject VARCHAR(255) NOT NULL,
    prefer_own_sale_rates BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (owner_subject)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
