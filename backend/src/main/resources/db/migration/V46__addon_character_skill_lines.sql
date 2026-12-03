-- #150: the profession skill lines of an uploaded character (the addon's profession keys, comma list), the World
-- professions' default for its owner. Nullable: imports before this have none.
ALTER TABLE addon_character
    ADD COLUMN skill_line_ids VARCHAR(255) NULL COMMENT 'Profession skill line ids from the addon, comma separated';
