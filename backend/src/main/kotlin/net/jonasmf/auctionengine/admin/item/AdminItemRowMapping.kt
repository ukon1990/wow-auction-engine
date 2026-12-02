package net.jonasmf.auctionengine.admin.item

import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.AdminExpansion
import net.jonasmf.auctionengine.generated.model.AdminItemFields
import net.jonasmf.auctionengine.generated.model.AdminItemReference
import net.jonasmf.auctionengine.generated.model.GameLocale
import net.jonasmf.auctionengine.locale.toGameLocale
import net.jonasmf.auctionengine.repository.toLocaleDTO
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.OffsetDateTime
import java.time.ZoneOffset

internal fun itemSelectSql(
    gameVersion: GameVersion,
    tableName: String,
    localeColumnSuffix: String,
): String =
    """
    SELECT
        i.id,
        base_item.id IS NOT NULL AS has_base,
        override_item.id IS NOT NULL AS has_override,
        i.name_id,
        COALESCE(name_l.$localeColumnSuffix, name_l.en_gb, name_l.en_us) AS item_name,
        name_l.en_us,
        name_l.en_gb,
        name_l.de_de,
        name_l.es_es,
        name_l.es_mx,
        name_l.fr_fr,
        name_l.it_it,
        name_l.ko_kr,
        name_l.pt_br,
        name_l.pt_pt,
        name_l.ru_ru,
        name_l.zh_cn,
        name_l.zh_tw,
        q.internal_id AS quality_id,
        q.type AS quality_type,
        COALESCE(q_l.$localeColumnSuffix, q_l.en_gb, q_l.en_us, q.type) AS quality_name,
        i.level,
        i.rank,
        i.required_level,
        i.media_url,
        i.media_source_url,
        c.id AS item_class_id,
        COALESCE(c_l.$localeColumnSuffix, c_l.en_gb, c_l.en_us) AS item_class_name,
        sc.internal_id AS item_subclass_internal_id,
        sc.subclass_id AS item_subclass_id,
        COALESCE(sc_l.$localeColumnSuffix, sc_l.en_gb, sc_l.en_us) AS item_subclass_name,
        inv.internal_id AS inventory_type_id,
        inv.type AS inventory_type,
        COALESCE(inv_l.$localeColumnSuffix, inv_l.en_gb, inv_l.en_us, inv.type) AS inventory_type_name,
        b.internal_id AS binding_id,
        b.type AS binding_type,
        COALESCE(b_l.$localeColumnSuffix, b_l.en_gb, b_l.en_us, b.type) AS binding_name,
        i.purchase_price,
        i.sell_price,
        i.max_count,
        i.is_equippable,
        i.is_stackable,
        i.purchase_quantity,
        e.id AS expansion_id,
        e.slug AS expansion_slug,
        e.major_version AS expansion_major_version,
        e.display_order AS expansion_display_order,
        COALESCE(e_l.$localeColumnSuffix, e_l.en_gb, e_l.en_us, e.slug) AS expansion_name,
        e_l.en_us AS expansion_en_us,
        e_l.en_gb AS expansion_en_gb,
        e_l.de_de AS expansion_de_de,
        e_l.es_es AS expansion_es_es,
        e_l.es_mx AS expansion_es_mx,
        e_l.fr_fr AS expansion_fr_fr,
        e_l.it_it AS expansion_it_it,
        e_l.ko_kr AS expansion_ko_kr,
        e_l.pt_br AS expansion_pt_br,
        e_l.pt_pt AS expansion_pt_pt,
        e_l.ru_ru AS expansion_ru_ru,
        e_l.zh_cn AS expansion_zh_cn,
        e_l.zh_tw AS expansion_zh_tw,
        i.override_note,
        i.created_at,
        i.updated_at
    FROM $tableName i
        LEFT JOIN `item` base_item
            ON base_item.id = i.id AND base_item.is_override = FALSE AND base_item.game_version_id = ${gameVersion.id}
        LEFT JOIN `item` override_item
            ON override_item.id = i.id AND override_item.is_override = TRUE AND override_item.game_version_id = ${gameVersion.id}
        LEFT JOIN locale name_l ON name_l.id = i.name_id
        LEFT JOIN item_quality q ON q.internal_id = i.quality_id
        LEFT JOIN locale q_l ON q_l.id = q.name_id
        LEFT JOIN item_class c ON c.id = i.item_class_id
        LEFT JOIN locale c_l ON c_l.id = c.name_id
        LEFT JOIN item_subclass sc ON sc.internal_id = i.item_subclass_id
        LEFT JOIN locale sc_l ON sc_l.id = sc.display_name_id
        LEFT JOIN inventory_type inv ON inv.internal_id = i.inventory_type_id
        LEFT JOIN locale inv_l ON inv_l.id = inv.name_id
        LEFT JOIN item_binding b ON b.internal_id = i.binding_id
        LEFT JOIN locale b_l ON b_l.id = b.name_id
        LEFT JOIN expansion e ON e.id = i.expansion_id
        LEFT JOIN locale e_l ON e_l.id = e.name_id
    """.trimIndent()

internal fun ResultSet.toAdminItemFields(): AdminItemFields =
    AdminItemFields(
        id = getInt("id"),
        name = getString("item_name"),
        nameLocales = nullableLong("name_id")?.let { toLocaleDTO().toGameLocale() },
        quality = reference("quality_id", "quality_name", "quality_type"),
        level = nullableInt("level"),
        rank = nullableInt("rank"),
        requiredLevel = nullableInt("required_level"),
        mediaUrl = getString("media_url"),
        mediaSourceUrl = getString("media_source_url"),
        itemClass = reference("item_class_id", "item_class_name"),
        itemSubclass = reference("item_subclass_id", "item_subclass_name"),
        inventoryType = reference("inventory_type_id", "inventory_type_name", "inventory_type"),
        binding = reference("binding_id", "binding_name", "binding_type"),
        purchasePrice = nullableInt("purchase_price"),
        sellPrice = nullableInt("sell_price"),
        maxCount = nullableInt("max_count"),
        isEquippable = nullableBoolean("is_equippable"),
        isStackable = nullableBoolean("is_stackable"),
        purchaseQuantity = nullableInt("purchase_quantity"),
        expansion = expansion(),
        overrideNote = getString("override_note"),
        createdAt = nullableTimestamp("created_at")?.toOffsetDateTime(),
        updatedAt = nullableTimestamp("updated_at")?.toOffsetDateTime(),
    )

private fun ResultSet.reference(
    idColumn: String,
    nameColumn: String,
    typeColumn: String? = null,
): AdminItemReference? {
    val id = nullableLong(idColumn) ?: return null
    return AdminItemReference(id = id, name = getString(nameColumn), type = typeColumn?.let { getString(it) })
}

private fun ResultSet.expansion(): AdminExpansion? {
    val id = nullableInt("expansion_id") ?: return null
    return AdminExpansion(
        id = id,
        slug = getString("expansion_slug"),
        name = getString("expansion_name"),
        nameLocales =
            GameLocale(
                enUS = getString("expansion_en_us"),
                enGB = getString("expansion_en_gb"),
                deDE = getString("expansion_de_de"),
                esES = getString("expansion_es_es"),
                esMX = getString("expansion_es_mx"),
                frFR = getString("expansion_fr_fr"),
                itIT = getString("expansion_it_it"),
                koKR = getString("expansion_ko_kr"),
                ptBR = getString("expansion_pt_br"),
                ptPT = getString("expansion_pt_pt"),
                ruRU = getString("expansion_ru_ru"),
                zhCN = getString("expansion_zh_cn"),
                zhTW = getString("expansion_zh_tw"),
            ),
        majorVersion = getInt("expansion_major_version"),
        displayOrder = getInt("expansion_display_order"),
    )
}

private fun ResultSet.nullableInt(column: String): Int? {
    val value = getInt(column)
    return if (wasNull()) null else value
}

private fun ResultSet.nullableLong(column: String): Long? {
    val value = getLong(column)
    return if (wasNull()) null else value
}

private fun ResultSet.nullableBoolean(column: String): Boolean? {
    val value = getBoolean(column)
    return if (wasNull()) null else value
}

private fun ResultSet.nullableTimestamp(column: String): Timestamp? = getTimestamp(column)

private fun Timestamp.toOffsetDateTime(): OffsetDateTime = toInstant().atOffset(ZoneOffset.UTC)
