-- Contributed auction scans: each collector's newest lowest unit buyout per house and item, for crafting costs where
-- WAE has no listing. Same ownership rules as the other contrib_* tables (V34). Never mixed into auction_stats_*.
-- house_id is a connected realm id, a commodity house id (CommodityRealms) or a synthetic Forever house id
-- (ForeverHouses). price is copper, seen_at unix seconds.
CREATE TABLE contrib_auction_price (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    house_id INT NOT NULL,
    item_id INT NOT NULL,
    price BIGINT NOT NULL,
    quantity INT DEFAULT NULL,
    seen_at BIGINT NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, house_id, item_id),
    -- item before house: with house first MariaDB used only the game version for the per-item price lookup.
    KEY idx_contrib_auction_price_item (game_version_id, item_id, house_id, seen_at),
    CONSTRAINT fk_contrib_auction_price_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_auction_price_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_auction_price_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
