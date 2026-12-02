CREATE OR REPLACE VIEW v_item AS
SELECT
    item_ids.id,
    item_ids.game_version_id,
    override_item.id IS NOT NULL AS is_override,
    COALESCE(override_item.is_equippable, base_item.is_equippable) AS is_equippable,
    COALESCE(override_item.is_stackable, base_item.is_stackable) AS is_stackable,
    COALESCE(override_item.level, base_item.level) AS level,
    COALESCE(override_item.rank, base_item.rank) AS rank,
    COALESCE(override_item.max_count, base_item.max_count) AS max_count,
    COALESCE(override_item.media_url, base_item.media_url) AS media_url,
    COALESCE(override_item.media_source_url, base_item.media_source_url) AS media_source_url,
    COALESCE(override_item.purchase_price, base_item.purchase_price) AS purchase_price,
    COALESCE(override_item.purchase_quantity, base_item.purchase_quantity) AS purchase_quantity,
    COALESCE(override_item.required_level, base_item.required_level) AS required_level,
    COALESCE(override_item.sell_price, base_item.sell_price) AS sell_price,
    COALESCE(override_item.binding_id, base_item.binding_id) AS binding_id,
    COALESCE(override_item.inventory_type_id, base_item.inventory_type_id) AS inventory_type_id,
    COALESCE(override_item.item_class_id, base_item.item_class_id) AS item_class_id,
    COALESCE(override_item.item_subclass_id, base_item.item_subclass_id) AS item_subclass_id,
    COALESCE(override_item.name_id, base_item.name_id) AS name_id,
    COALESCE(override_item.quality_id, base_item.quality_id) AS quality_id,
    COALESCE(override_item.expansion_id, base_item.expansion_id) AS expansion_id,
    override_item.override_note,
    COALESCE(override_item.created_at, base_item.created_at) AS created_at,
    COALESCE(override_item.updated_at, base_item.updated_at) AS updated_at
FROM (
    SELECT DISTINCT id, game_version_id
    FROM `item`
) item_ids
    LEFT JOIN `item` base_item
        ON base_item.id = item_ids.id
        AND base_item.game_version_id = item_ids.game_version_id
        AND base_item.is_override = FALSE
    LEFT JOIN `item` override_item
        ON override_item.id = item_ids.id
        AND override_item.game_version_id = item_ids.game_version_id
        AND override_item.is_override = TRUE;

CREATE OR REPLACE VIEW v_recipe AS
SELECT
    recipe_ids.id,
    recipe_ids.game_version_id,
    override_recipe.id IS NOT NULL AS is_override,
    COALESCE(override_recipe.crafted_item_id, base_recipe.crafted_item_id) AS crafted_item_id,
    COALESCE(override_recipe.crafted_quantity, base_recipe.crafted_quantity) AS crafted_quantity,
    COALESCE(override_recipe.last_modified, base_recipe.last_modified) AS last_modified,
    COALESCE(override_recipe.media_url, base_recipe.media_url) AS media_url,
    COALESCE(override_recipe.media_source_url, base_recipe.media_source_url) AS media_source_url,
    COALESCE(override_recipe.rank, base_recipe.rank) AS rank,
    COALESCE(override_recipe.required_skill_level, base_recipe.required_skill_level) AS required_skill_level,
    COALESCE(override_recipe.description_id, base_recipe.description_id) AS description_id,
    COALESCE(override_recipe.name_id, base_recipe.name_id) AS name_id,
    COALESCE(override_recipe.profession_category_id, base_recipe.profession_category_id) AS profession_category_id,
    override_recipe.override_note,
    COALESCE(override_recipe.created_at, base_recipe.created_at) AS created_at,
    COALESCE(override_recipe.updated_at, base_recipe.updated_at) AS updated_at
FROM (
    SELECT id, game_version_id
    FROM recipe
    WHERE is_override = FALSE
) recipe_ids
    LEFT JOIN recipe base_recipe
        ON base_recipe.id = recipe_ids.id
        AND base_recipe.game_version_id = recipe_ids.game_version_id
        AND base_recipe.is_override = FALSE
    LEFT JOIN recipe override_recipe
        ON override_recipe.id = recipe_ids.id
        AND override_recipe.game_version_id = recipe_ids.game_version_id
        AND override_recipe.is_override = TRUE;

CREATE OR REPLACE VIEW v_recipe_reagent AS
SELECT
    selected_reagents.internal_id,
    selected_reagents.recipe_id,
    selected_reagents.game_version_id,
    selected_reagents.item_id,
    selected_reagents.quantity,
    selected_reagents.name_id,
    selected_reagents.sort_order,
    selected_reagents.is_override
FROM recipe recipe_ids
    JOIN recipe_reagent selected_reagents
        ON selected_reagents.recipe_id = recipe_ids.id
        AND selected_reagents.game_version_id = recipe_ids.game_version_id
        AND selected_reagents.is_override = TRUE
WHERE recipe_ids.is_override = TRUE
UNION ALL
SELECT
    base_reagents.internal_id,
    base_reagents.recipe_id,
    base_reagents.game_version_id,
    base_reagents.item_id,
    base_reagents.quantity,
    base_reagents.name_id,
    base_reagents.sort_order,
    base_reagents.is_override
FROM recipe base_recipe
    JOIN recipe_reagent base_reagents
        ON base_reagents.recipe_id = base_recipe.id
        AND base_reagents.game_version_id = base_recipe.game_version_id
        AND base_reagents.is_override = FALSE
WHERE base_recipe.is_override = FALSE
  AND NOT EXISTS (
      SELECT 1
      FROM recipe_reagent override_reagents
      WHERE override_reagents.recipe_id = base_recipe.id
        AND override_reagents.game_version_id = base_recipe.game_version_id
        AND override_reagents.is_override = TRUE
  );

CREATE OR REPLACE VIEW v_recipe_crafted_output AS
SELECT
    override_outputs.id,
    override_outputs.recipe_id,
    override_outputs.game_version_id,
    override_outputs.sort_order,
    override_outputs.is_override,
    override_outputs.crafted_item_id,
    override_outputs.crafted_quantity,
    override_outputs.required_skill_level
FROM recipe_crafted_output override_outputs
WHERE override_outputs.is_override = TRUE
UNION ALL
SELECT
    NULL AS id,
    effective_recipe.id AS recipe_id,
    effective_recipe.game_version_id,
    0 AS sort_order,
    FALSE AS is_override,
    effective_recipe.crafted_item_id,
    COALESCE(NULLIF(effective_recipe.crafted_quantity, 0), 1) AS crafted_quantity,
    effective_recipe.required_skill_level
FROM v_recipe effective_recipe
WHERE effective_recipe.crafted_item_id IS NOT NULL
  AND NOT EXISTS (
      SELECT 1
      FROM recipe_crafted_output override_outputs
      WHERE override_outputs.recipe_id = effective_recipe.id
        AND override_outputs.game_version_id = effective_recipe.game_version_id
        AND override_outputs.is_override = TRUE
  );
