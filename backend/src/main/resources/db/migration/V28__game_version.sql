-- WoW Forever support: every realm and catalogue row belongs to a game version. Existing rows become retail (1).
CREATE TABLE game_version (
    id TINYINT UNSIGNED NOT NULL,
    code VARCHAR(16) NOT NULL,
    name VARCHAR(64) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_game_version_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3 COLLATE=utf8mb3_general_ci;

INSERT INTO game_version (id, code, name)
VALUES (1, 'retail', 'Retail'), (2, 'forever', 'WoW Forever');

-- Realms: plain attribute. The app no longer maps game_build; the defaults keep the previous version working
-- (it reads realm.game_build as a non-null enum where 1 = RETAIL). Drop both game_build columns later.
ALTER TABLE realm
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    ALTER COLUMN game_build SET DEFAULT 1,
    ADD CONSTRAINT fk_realm_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id);

ALTER TABLE connected_realm
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    ADD CONSTRAINT fk_connected_realm_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id);

ALTER TABLE auction_house
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    MODIFY COLUMN game_build INT NOT NULL DEFAULT 0,
    ADD KEY idx_auction_house_region_game_version_update (region, game_version_id, auto_update, next_update),
    ADD CONSTRAINT fk_auction_house_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id);

-- Catalogue: Forever reuses Blizzard ids with different data, so the game version joins the keys.
ALTER TABLE item
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (id, game_version_id, is_override),
    ADD CONSTRAINT fk_item_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id);

ALTER TABLE item_fetch_failure
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (item_id, game_version_id),
    ADD CONSTRAINT fk_item_fetch_failure_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id);

-- Child foreign keys on (recipe_id, is_override) / (*_id) must go before the parent keys change.
ALTER TABLE recipe_reagent DROP FOREIGN KEY fk_recipe_reagent_recipe_base;
ALTER TABLE recipe_reagent DROP INDEX IF EXISTS fk_recipe_reagent_recipe_base;
ALTER TABLE recipe_crafted_output DROP FOREIGN KEY fk_recipe_crafted_output_recipe;
ALTER TABLE skill_tier DROP FOREIGN KEY FK511dco52x4vrhaa1d3529w2pp;
ALTER TABLE profession_category DROP FOREIGN KEY FK1e5v73lcnyjb78upo08dj4l1;
-- Retail-only modified crafting slots keep recipe_id alone; a FK on recipe(id) would block deleting a Forever (or
-- override) recipe that shares the id. The sync deletes slots before their recipes.
ALTER TABLE modified_crafting_slot DROP FOREIGN KEY FK27jyk3ij3eaqwhcw83o9vrnot;

ALTER TABLE recipe
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (id, game_version_id, is_override),
    DROP INDEX idx_recipe_crafted_item_override,
    ADD KEY idx_recipe_crafted_item_override (crafted_item_id, game_version_id, is_override),
    ADD CONSTRAINT fk_recipe_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id);

ALTER TABLE recipe_reagent
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    DROP INDEX uk_recipe_reagent_recipe_sort_override,
    ADD UNIQUE KEY uk_recipe_reagent_recipe_sort_override (recipe_id, game_version_id, is_override, sort_order),
    ADD CONSTRAINT fk_recipe_reagent_recipe_base
        FOREIGN KEY (recipe_id, game_version_id, is_override) REFERENCES recipe (id, game_version_id, is_override)
        ON DELETE CASCADE;

ALTER TABLE recipe_crafted_output
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    DROP INDEX uk_recipe_crafted_output_sort_override,
    DROP INDEX idx_recipe_crafted_output_recipe_override,
    ADD UNIQUE KEY uk_recipe_crafted_output_sort_override (recipe_id, game_version_id, is_override, sort_order),
    ADD CONSTRAINT fk_recipe_crafted_output_recipe
        FOREIGN KEY (recipe_id, game_version_id, is_override) REFERENCES recipe (id, game_version_id, is_override)
        ON DELETE CASCADE;

ALTER TABLE profession
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (id, game_version_id),
    ADD CONSTRAINT fk_profession_game_version FOREIGN KEY (game_version_id) REFERENCES game_version (id);

ALTER TABLE skill_tier
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (id, game_version_id),
    DROP INDEX FK511dco52x4vrhaa1d3529w2pp,
    ADD CONSTRAINT fk_skill_tier_profession
        FOREIGN KEY (profession_id, game_version_id) REFERENCES profession (id, game_version_id);

ALTER TABLE profession_category
    ADD COLUMN game_version_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
    DROP INDEX FK1e5v73lcnyjb78upo08dj4l1,
    ADD CONSTRAINT fk_profession_category_skill_tier
        FOREIGN KEY (skill_tier_id, game_version_id) REFERENCES skill_tier (id, game_version_id);
