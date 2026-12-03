-- Private Tradewright data. Additive only, so the previous app version keeps working.
-- seen_at is unix seconds, ledger ts_ms unix milliseconds, days are days since 1970-01-01 (UTC).
-- Holdings, warband bank and daily income belong to one import and go with it (ON DELETE CASCADE);
-- reads use the owner's newest complete personal import of the game version.

ALTER TABLE addon_character
    ADD COLUMN money BIGINT DEFAULT NULL,
    ADD COLUMN seen_at BIGINT DEFAULT NULL;

CREATE TABLE addon_holding (
    character_id BIGINT NOT NULL,
    item_id INT NOT NULL,
    bags INT NOT NULL,
    bank INT NOT NULL,
    PRIMARY KEY (character_id, item_id),
    CONSTRAINT fk_addon_holding_character FOREIGN KEY (character_id) REFERENCES addon_character (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- The account-wide warband bank, counted once per import.
CREATE TABLE addon_warband_holding (
    import_id BIGINT NOT NULL,
    item_id INT NOT NULL,
    count INT NOT NULL,
    PRIMARY KEY (import_id, item_id),
    CONSTRAINT fk_addon_warband_holding_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE addon_income (
    character_id BIGINT NOT NULL,
    day INT NOT NULL,
    source VARCHAR(16) NOT NULL,
    gain BIGINT NOT NULL,
    spend BIGINT NOT NULL,
    PRIMARY KEY (character_id, day, source),
    CONSTRAINT fk_addon_income_character FOREIGN KEY (character_id) REFERENCES addon_character (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Kept across uploads by natural key. seq is the occurrence index among identical events in one upload, so real
-- repeats survive while a re-upload matches the same rows. import_id is the newest import that carried the event.
-- character_key is the private "Name-Realm" key, read by the owner only. The *_key columns make NULL prices comparable.
CREATE TABLE addon_ledger_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    import_id BIGINT NOT NULL,
    owner_subject VARCHAR(255) NOT NULL,
    game_version_id TINYINT UNSIGNED NOT NULL,
    character_key VARCHAR(130) COLLATE utf8mb4_bin NOT NULL,
    ts_ms BIGINT NOT NULL,
    kind VARCHAR(8) NOT NULL,
    item_id INT NOT NULL,
    quantity INT NOT NULL,
    unit_copper BIGINT DEFAULT NULL,
    total_copper BIGINT DEFAULT NULL,
    net_copper BIGINT DEFAULT NULL,
    deposit_copper BIGINT DEFAULT NULL,
    source VARCHAR(16) DEFAULT NULL,
    seq INT NOT NULL,
    unit_copper_key BIGINT AS (COALESCE(unit_copper, -1)) STORED,
    total_copper_key BIGINT AS (COALESCE(total_copper, -1)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_addon_ledger_event_natural (
        owner_subject, game_version_id, character_key, ts_ms, kind, item_id, quantity, unit_copper_key, total_copper_key, seq
    ),
    KEY idx_addon_ledger_event_owner_ts (owner_subject, game_version_id, ts_ms),
    KEY idx_addon_ledger_event_import (import_id),
    CONSTRAINT fk_addon_ledger_event_import FOREIGN KEY (import_id) REFERENCES addon_import (id) ON DELETE CASCADE,
    CONSTRAINT fk_addon_ledger_event_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
