package net.jonasmf.auctionengine.admin.item

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.dbo.rds.LocaleSourceType
import net.jonasmf.auctionengine.generated.model.AdminItem
import net.jonasmf.auctionengine.generated.model.AdminItemCreateRequest
import net.jonasmf.auctionengine.generated.model.AdminItemFields
import net.jonasmf.auctionengine.generated.model.AdminItemOverrideRequest
import net.jonasmf.auctionengine.generated.model.AdminItemRecipe
import net.jonasmf.auctionengine.generated.model.AdminRecipeSearchResult
import net.jonasmf.auctionengine.generated.model.PageMetadata
import net.jonasmf.auctionengine.locale.toLocaleDTO
import net.jonasmf.auctionengine.repository.LocaleJdbcRepository
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import kotlin.math.ceil

@Repository
class AdminItemRepository(
    private val jdbcTemplate: JdbcTemplate,
    private val localeJdbcRepository: LocaleJdbcRepository,
) : AdminItemRepositoryPort {
    override fun searchItems(
        gameVersion: GameVersion,
        query: String?,
        hasBase: Boolean?,
        hasOverride: Boolean?,
        itemClassId: Int?,
        itemSubclassId: Int?,
        expansionId: Int?,
        hasRecipe: Boolean?,
        page: Int,
        pageSize: Int,
        localeColumnSuffix: String,
    ): AdminItemSearchResult {
        val params = mutableListOf<Any?>()
        val whereSql =
            itemSearchWhereSql(
                gameVersion,
                query,
                hasBase,
                hasOverride,
                itemClassId,
                itemSubclassId,
                expansionId,
                hasRecipe,
                localeColumnSuffix,
                params,
            )
        val count =
            jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM v_item i
                    LEFT JOIN `item` base_item
                        ON base_item.id = i.id AND base_item.is_override = FALSE AND base_item.game_version_id = ${gameVersion.id}
                    LEFT JOIN `item` override_item
                        ON override_item.id = i.id AND override_item.is_override = TRUE AND override_item.game_version_id = ${gameVersion.id}
                    LEFT JOIN locale name_l ON name_l.id = i.name_id
                $whereSql
                """.trimIndent(),
                Long::class.java,
                *params.toTypedArray(),
            ) ?: 0

        val offset = (page - 1) * pageSize
        val itemParams = params.toMutableList()
        itemParams += pageSize
        itemParams += offset
        val items =
            jdbcTemplate.query(
                """
                ${itemSelectSql(gameVersion, "v_item", localeColumnSuffix)}
                $whereSql
                ORDER BY i.id
                LIMIT ? OFFSET ?
                """.trimIndent(),
                { rs, _ ->
                    AdminItem(
                        id = rs.getInt("id"),
                        hasBase = rs.getBoolean("has_base"),
                        hasOverride = rs.getBoolean("has_override"),
                        effective = rs.toAdminItemFields(),
                    )
                },
                *itemParams.toTypedArray(),
            )
        return AdminItemSearchResult(
            items = items.withRecipes(gameVersion, localeColumnSuffix),
            totalItems = count,
        )
    }

    override fun pageMetadata(
        page: Int,
        pageSize: Int,
        totalItems: Long,
    ): PageMetadata =
        PageMetadata(
            page = page,
            pageSize = pageSize,
            totalItems = totalItems,
            totalPages = if (totalItems == 0L) 0 else ceil(totalItems.toDouble() / pageSize).toInt(),
        )

    override fun findItemRows(
        gameVersion: GameVersion,
        id: Int,
        localeColumnSuffix: String,
    ): AdminItemRows? {
        val effective =
            findFields(gameVersion, "v_item", "i.id = ?", localeColumnSuffix, id)
                ?.withRecipes(gameVersion, localeColumnSuffix)
                ?: return null
        return AdminItemRows(
            effective = effective,
            base = findFields(gameVersion, "`item`", "i.id = ? AND i.is_override = FALSE", localeColumnSuffix, id),
            override = findFields(gameVersion, "`item`", "i.id = ? AND i.is_override = TRUE", localeColumnSuffix, id),
        )
    }

    override fun hasAnyItemRow(
        gameVersion: GameVersion,
        id: Int,
    ): Boolean =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM `item` WHERE id = ? AND game_version_id = ${gameVersion.id}",
            Long::class.java,
            id,
        )!! > 0

    override fun hasBaseItem(
        gameVersion: GameVersion,
        id: Int,
    ): Boolean =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM `item` WHERE id = ? AND is_override = FALSE AND game_version_id = ${gameVersion.id}",
            Long::class.java,
            id,
        )!! > 0

    override fun hasOverrideItem(
        gameVersion: GameVersion,
        id: Int,
    ): Boolean =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM `item` WHERE id = ? AND is_override = TRUE AND game_version_id = ${gameVersion.id}",
            Long::class.java,
            id,
        )!! > 0

    override fun qualityId(type: String): Long? = lookupIdByType("item_quality", type)

    override fun inventoryTypeId(type: String): Long? = lookupIdByType("inventory_type", type)

    override fun bindingId(type: String): Long? = lookupIdByType("item_binding", type)

    override fun itemClassExists(id: Int): Boolean =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM item_class WHERE id = ?",
            Long::class.java,
            id,
        )!! > 0

    override fun itemSubclassInternalId(
        classId: Int,
        subclassId: Int,
    ): Long? =
        jdbcTemplate
            .query(
                "SELECT internal_id FROM item_subclass WHERE class_id = ? AND subclass_id = ?",
                { rs, _ -> rs.getLong("internal_id") },
                classId,
                subclassId,
            ).firstOrNull()

    override fun expansionExists(expansionId: Int): Boolean =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM expansion WHERE id = ?",
            Long::class.java,
            expansionId,
        )!! > 0

    override fun upsertOverride(
        gameVersion: GameVersion,
        id: Int,
        request: AdminItemOverrideRequest,
        itemSubclassInternalId: Long?,
    ) {
        val nameId =
            request.nameLocales?.let {
                localeJdbcRepository.upsert(
                    LocaleSourceType.ITEM,
                    gameVersion.localeKey("override", id),
                    "name",
                    it.toLocaleDTO(),
                )
            }
        jdbcTemplate.update(
            """
            INSERT INTO `item` (
                id,
                game_version_id,
                is_override,
                name_id,
                quality_id,
                level,
                required_level,
                media_url,
                media_source_url,
                item_class_id,
                item_subclass_id,
                inventory_type_id,
                binding_id,
                purchase_price,
                sell_price,
                max_count,
                is_equippable,
                is_stackable,
                purchase_quantity,
                expansion_id,
                override_note
            ) VALUES (?, ?, TRUE, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE
                name_id = VALUES(name_id),
                quality_id = VALUES(quality_id),
                level = VALUES(level),
                required_level = VALUES(required_level),
                media_url = VALUES(media_url),
                media_source_url = VALUES(media_source_url),
                item_class_id = VALUES(item_class_id),
                item_subclass_id = VALUES(item_subclass_id),
                inventory_type_id = VALUES(inventory_type_id),
                binding_id = VALUES(binding_id),
                purchase_price = VALUES(purchase_price),
                sell_price = VALUES(sell_price),
                max_count = VALUES(max_count),
                is_equippable = VALUES(is_equippable),
                is_stackable = VALUES(is_stackable),
                purchase_quantity = VALUES(purchase_quantity),
                expansion_id = VALUES(expansion_id),
                override_note = VALUES(override_note)
            """.trimIndent(),
            id,
            gameVersion.id,
            nameId,
            request.qualityType?.let { qualityId(it) },
            request.level,
            request.requiredLevel,
            request.mediaUrl,
            request.mediaSourceUrl,
            request.itemClassId,
            itemSubclassInternalId,
            request.inventoryType?.let { inventoryTypeId(it) },
            request.bindingType?.let { bindingId(it) },
            request.purchasePrice,
            request.sellPrice,
            request.maxCount,
            request.isEquippable,
            request.isStackable,
            request.purchaseQuantity,
            request.expansionId,
            request.overrideNote,
        )
    }

    override fun createOverrideOnly(
        gameVersion: GameVersion,
        request: AdminItemCreateRequest,
        itemSubclassInternalId: Long,
    ) {
        upsertOverride(
            gameVersion,
            request.id,
            AdminItemOverrideRequest(
                nameLocales = request.nameLocales,
                qualityType = request.qualityType,
                level = request.level,
                requiredLevel = request.requiredLevel,
                mediaUrl = request.mediaUrl,
                mediaSourceUrl = request.mediaSourceUrl,
                itemClassId = request.itemClassId,
                itemSubclassId = request.itemSubclassId,
                inventoryType = request.inventoryType,
                bindingType = request.bindingType,
                purchasePrice = request.purchasePrice,
                sellPrice = request.sellPrice,
                maxCount = request.maxCount,
                isEquippable = request.isEquippable,
                isStackable = request.isStackable,
                purchaseQuantity = request.purchaseQuantity,
                expansionId = request.expansionId,
                overrideNote = request.overrideNote,
            ),
            itemSubclassInternalId,
        )
    }

    override fun deleteOverride(
        gameVersion: GameVersion,
        id: Int,
    ): Boolean =
        jdbcTemplate.update("DELETE FROM `item` WHERE id = ? AND is_override = TRUE AND game_version_id = ${gameVersion.id}", id) > 0

    override fun recipeExists(
        gameVersion: GameVersion,
        recipeId: Int,
    ): Boolean =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM recipe WHERE id = ? AND game_version_id = ${gameVersion.id}",
            Long::class.java,
            recipeId,
        )!! > 0

    override fun searchRecipes(
        gameVersion: GameVersion,
        query: String?,
        limit: Int,
        localeColumnSuffix: String,
    ): List<AdminRecipeSearchResult> {
        val params = mutableListOf<Any?>()
        val whereSql = recipeSearchWhereSql(query, localeColumnSuffix, params)
        params += limit
        return jdbcTemplate.query(
            """
            SELECT
                r.id AS recipe_id,
                COALESCE(r_l.$localeColumnSuffix, r_l.en_gb, r_l.en_us, CAST(r.id AS CHAR)) AS recipe_name,
                COALESCE(p_l.$localeColumnSuffix, p_l.en_gb, p_l.en_us, CAST(p.id AS CHAR), 'Unknown profession') AS profession_name,
                COALESCE(st_l.$localeColumnSuffix, st_l.en_gb, st_l.en_us, CAST(st.id AS CHAR), 'Unknown skill tier') AS skill_tier_name,
                COALESCE(pc_l.$localeColumnSuffix, pc_l.en_gb, pc_l.en_us, CAST(pc.internal_id AS CHAR), 'Unknown category') AS profession_category_name,
                r.crafted_item_id,
                COALESCE(item_l.$localeColumnSuffix, item_l.en_gb, item_l.en_us, CAST(r.crafted_item_id AS CHAR)) AS crafted_item_name,
                r.crafted_quantity
            FROM v_recipe r
                LEFT JOIN locale r_l ON r_l.id = r.name_id
                LEFT JOIN profession_category pc ON pc.internal_id = r.profession_category_id
                LEFT JOIN locale pc_l ON pc_l.id = pc.name_id
                LEFT JOIN skill_tier st ON st.id = pc.skill_tier_id AND st.game_version_id = ${gameVersion.id}
                LEFT JOIN locale st_l ON st_l.id = st.name_id
                LEFT JOIN profession p ON p.id = st.profession_id AND p.game_version_id = ${gameVersion.id}
                LEFT JOIN locale p_l ON p_l.id = p.name_id
                LEFT JOIN v_item crafted_item ON crafted_item.id = r.crafted_item_id AND crafted_item.game_version_id = ${gameVersion.id}
                LEFT JOIN locale item_l ON item_l.id = crafted_item.name_id
            WHERE r.game_version_id = ${gameVersion.id} $whereSql
            ORDER BY profession_name, skill_tier_name, profession_category_name, recipe_name, r.id
            LIMIT ?
            """.trimIndent(),
            { rs, _ ->
                AdminRecipeSearchResult(
                    recipeId = rs.getInt("recipe_id"),
                    name = rs.getString("recipe_name"),
                    professionName = rs.getString("profession_name"),
                    skillTierName = rs.getString("skill_tier_name"),
                    professionCategoryName = rs.getString("profession_category_name"),
                    craftedItemId = rs.getObject("crafted_item_id", Int::class.javaObjectType),
                    craftedItemName = rs.getString("crafted_item_name"),
                    craftedQuantity = rs.getObject("crafted_quantity", Int::class.javaObjectType),
                )
            },
            *params.toTypedArray(),
        )
    }

    override fun updateRecipeCraftedItem(
        gameVersion: GameVersion,
        recipeId: Int,
        craftedItemId: Int?,
        craftedQuantity: Int?,
    ): Boolean =
        jdbcTemplate.update(
            """
            UPDATE recipe
            SET crafted_item_id = ?, crafted_quantity = ?
            WHERE id = ? AND is_override = FALSE AND game_version_id = ${gameVersion.id}
            """.trimIndent(),
            craftedItemId,
            craftedQuantity,
            recipeId,
        ) > 0

    private fun lookupIdByType(
        tableName: String,
        type: String,
    ): Long? =
        jdbcTemplate
            .query(
                "SELECT internal_id FROM $tableName WHERE type = ?",
                { rs, _ -> rs.getLong("internal_id") },
                type,
            ).firstOrNull()

    private fun findFields(
        gameVersion: GameVersion,
        tableName: String,
        whereSql: String,
        localeColumnSuffix: String,
        vararg params: Any?,
    ): AdminItemFields? =
        jdbcTemplate
            .query(
                """
                ${itemSelectSql(gameVersion, tableName, localeColumnSuffix)}
                WHERE i.game_version_id = ${gameVersion.id} AND $whereSql
                """.trimIndent(),
                { rs, _ -> rs.toAdminItemFields() },
                *params,
            ).firstOrNull()

    private fun AdminItemFields.withRecipes(
        gameVersion: GameVersion,
        localeColumnSuffix: String,
    ): AdminItemFields =
        copy(recipes = recipesByItemId(gameVersion, listOf(id ?: return this), localeColumnSuffix)[id].orEmpty())

    private fun List<AdminItem>.withRecipes(
        gameVersion: GameVersion,
        localeColumnSuffix: String,
    ): List<AdminItem> {
        val recipesByItemId = recipesByItemId(gameVersion, map { it.id }, localeColumnSuffix)
        return map { item ->
            item.copy(effective = item.effective.copy(recipes = recipesByItemId[item.id].orEmpty()))
        }
    }

    private fun recipesByItemId(
        gameVersion: GameVersion,
        itemIds: List<Int>,
        localeColumnSuffix: String,
    ): Map<Int, List<AdminItemRecipe>> {
        if (itemIds.isEmpty()) return emptyMap()
        val placeholders = itemIds.joinToString(",") { "?" }
        return jdbcTemplate
            .query(
                """
                SELECT
                    o.crafted_item_id,
                    r.id AS recipe_id,
                    COALESCE(r_l.$localeColumnSuffix, r_l.en_gb, r_l.en_us, CAST(r.id AS CHAR)) AS recipe_name,
                    COALESCE(p_l.$localeColumnSuffix, p_l.en_gb, p_l.en_us, CAST(p.id AS CHAR), 'Unknown profession') AS profession_name
                FROM v_recipe r
                    INNER JOIN v_recipe_crafted_output o
                        ON o.recipe_id = r.id AND o.game_version_id = ${gameVersion.id}
                    LEFT JOIN locale r_l ON r_l.id = r.name_id
                    LEFT JOIN profession_category pc ON pc.internal_id = r.profession_category_id
                    LEFT JOIN skill_tier st ON st.id = pc.skill_tier_id AND st.game_version_id = ${gameVersion.id}
                    LEFT JOIN profession p ON p.id = st.profession_id AND p.game_version_id = ${gameVersion.id}
                    LEFT JOIN locale p_l ON p_l.id = p.name_id
                WHERE r.game_version_id = ${gameVersion.id} AND o.crafted_item_id IN ($placeholders)
                ORDER BY o.crafted_item_id, profession_name, recipe_name, r.id
                """.trimIndent(),
                { rs, _ ->
                    rs.getInt("crafted_item_id") to
                        AdminItemRecipe(
                            recipeId = rs.getInt("recipe_id"),
                            name = rs.getString("recipe_name"),
                            professionName = rs.getString("profession_name"),
                        )
                },
                *itemIds.toTypedArray(),
            ).groupBy({ it.first }, { it.second })
    }

    private fun itemSearchWhereSql(
        gameVersion: GameVersion,
        query: String?,
        hasBase: Boolean?,
        hasOverride: Boolean?,
        itemClassId: Int?,
        itemSubclassId: Int?,
        expansionId: Int?,
        hasRecipe: Boolean?,
        localeColumnSuffix: String,
        params: MutableList<Any?>,
    ): String {
        val clauses = mutableListOf("i.game_version_id = ${gameVersion.id}")
        val normalizedQuery = query?.trim().orEmpty()
        if (normalizedQuery.isNotEmpty()) {
            normalizedQuery.toIntOrNull()?.let { itemId ->
                clauses += "i.id = ?"
                params += itemId
            } ?: run {
                val likeQuery = "%$normalizedQuery%"
                clauses +=
                    """
                    (
                        name_l.$localeColumnSuffix LIKE ?
                        OR name_l.en_gb LIKE ?
                        OR name_l.en_us LIKE ?
                    )
                    """.trimIndent()
                params += likeQuery
                params += likeQuery
                params += likeQuery
            }
        }
        if (hasBase != null) {
            clauses += if (hasBase) "base_item.id IS NOT NULL" else "base_item.id IS NULL"
        }
        if (hasOverride != null) {
            clauses += if (hasOverride) "override_item.id IS NOT NULL" else "override_item.id IS NULL"
        }
        itemClassId?.let {
            clauses += "i.item_class_id = ?"
            params += it
        }
        itemSubclassId?.let {
            clauses +=
                """
                EXISTS (
                    SELECT 1
                    FROM item_subclass isc
                    WHERE isc.internal_id = i.item_subclass_id
                      AND isc.class_id <=> i.item_class_id
                      AND isc.subclass_id = ?
                )
                """.trimIndent()
            params += it
        }
        expansionId?.let {
            clauses += "i.expansion_id = ?"
            params += it
        }
        if (hasRecipe != null) {
            clauses +=
                if (hasRecipe) {
                    "EXISTS (SELECT 1 FROM v_recipe_crafted_output r WHERE r.crafted_item_id = i.id AND r.game_version_id = ${gameVersion.id})"
                } else {
                    "NOT EXISTS (SELECT 1 FROM v_recipe_crafted_output r WHERE r.crafted_item_id = i.id AND r.game_version_id = ${gameVersion.id})"
                }
        }
        return "WHERE ${clauses.joinToString(" AND ")}"
    }

    private fun recipeSearchWhereSql(
        query: String?,
        localeColumnSuffix: String,
        params: MutableList<Any?>,
    ): String {
        val normalizedQuery = query?.trim().orEmpty()
        if (normalizedQuery.isEmpty()) return ""
        normalizedQuery.toIntOrNull()?.let { recipeId ->
            params += recipeId
            return "AND r.id = ?"
        }
        val likeQuery = "%$normalizedQuery%"
        params += likeQuery
        params += likeQuery
        params += likeQuery
        return """
            AND (
                r_l.$localeColumnSuffix LIKE ?
                OR r_l.en_gb LIKE ?
                OR r_l.en_us LIKE ?
            )
            """.trimIndent()
    }
}
