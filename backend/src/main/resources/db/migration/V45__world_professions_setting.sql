-- The professions the World page values mobs and loot with by default (#150): a comma list of skinning, herbalism,
-- mining, enchanting and pickpocket; NULL until the user saves a choice, empty for none. Nullable column only, so the
-- previous app version keeps working.
ALTER TABLE addon_setting ADD COLUMN world_professions VARCHAR(64) NULL;
