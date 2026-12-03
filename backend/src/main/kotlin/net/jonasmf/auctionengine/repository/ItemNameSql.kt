package net.jonasmf.auctionengine.repository

/**
 * Joins an item's name (`vn`), quality (`vq`), icon (`vi`) and class and subclass names (`vcn`, `vscn`) for
 * [itemColumn] of [gameVersionId]; select them with [itemColumns].
 */
fun itemJoin(
    itemColumn: String,
    gameVersionId: Int,
): String =
    """
    LEFT JOIN v_item vi ON vi.id = $itemColumn AND vi.game_version_id = $gameVersionId
    LEFT JOIN locale vn ON vn.id = vi.name_id
    LEFT JOIN item_quality vq ON vq.internal_id = vi.quality_id
    LEFT JOIN item_class vc ON vc.id = vi.item_class_id
    LEFT JOIN locale vcn ON vcn.id = vc.name_id
    LEFT JOIN item_subclass vsc ON vsc.internal_id = vi.item_subclass_id AND vsc.class_id = vi.item_class_id
    LEFT JOIN locale vscn ON vscn.id = vsc.display_name_id
    """.trimIndent()

fun itemColumns(locale: String): String =
    "COALESCE(vn.$locale, vn.en_gb, vn.en_us) AS item_name, vq.type AS item_quality, vi.media_url AS item_media_url, " +
        "COALESCE(vcn.$locale, vcn.en_gb, vcn.en_us) AS item_class_name, " +
        "COALESCE(vscn.$locale, vscn.en_gb, vscn.en_us) AS item_subclass_name"
