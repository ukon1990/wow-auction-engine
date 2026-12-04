-- Contributed auction deposits (TradewrightAuctionDB.auction.itemDepositPerUnit): each collector's newest deposit per unit
-- of an item, copper, as the game charged it for the player's chosen duration. Crafting profit subtracts the expected
-- deposit loss from the median over collectors. Same ownership rules as the other contrib_* tables (V34). New table only.
CREATE TABLE contrib_item_deposit (
    collector_id BIGINT NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    item_id INT NOT NULL,
    deposit DOUBLE NOT NULL,
    import_id BIGINT NOT NULL,
    PRIMARY KEY (collector_id, game_version_id, item_id),
    KEY idx_contrib_item_deposit_item (game_version_id, item_id, deposit),
    CONSTRAINT fk_contrib_item_deposit_collector FOREIGN KEY (collector_id) REFERENCES addon_collector (id) ON DELETE CASCADE,
    CONSTRAINT fk_contrib_item_deposit_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id),
    CONSTRAINT fk_contrib_item_deposit_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
