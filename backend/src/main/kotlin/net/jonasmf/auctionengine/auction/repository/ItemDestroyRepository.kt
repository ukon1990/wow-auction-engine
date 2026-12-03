package net.jonasmf.auctionengine.auction.repository

import net.jonasmf.auctionengine.addon.dataBuild
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.DataBuild
import net.jonasmf.auctionengine.repository.itemColumns
import net.jonasmf.auctionengine.repository.itemJoin
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository

/** One result of one yield source of a destroy group, priced on the house; see [DestroyValueSql]. */
data class DestroyYieldRow(
    val groupKey: String,
    val source: String,
    /** 1 to 3 give a value, lower is better (see [DestroyValueSql.ctes]). */
    val pick: Int,
    val casts: Int?,
    val inputs: Int?,
    val players: Int?,
    val resultItemId: Int,
    val name: String?,
    val quality: String?,
    val mediaUrl: String?,
    val perInput: Double,
    val chance: Double?,
    val price: Long?,
    val priceSource: String?,
    /** The AH price was capped at its usual price (see [RecipeReagentPricingSql.priceChainSql]). */
    val priceCapped: Boolean,
    val value: Double?,
    /** The destroyed item's own current price on the house. */
    val buyPrice: Long?,
    /** Community yields' patch rule. */
    val dataBuild: DataBuild?,
)

@Repository
class ItemDestroyRepository(
    private val jdbcTemplate: JdbcTemplate,
) {
    /** Every source's yields of the groups [itemId] belongs to, best source first; [ownSubject] as in [DestroyValueSql]. */
    fun yields(
        gameVersion: GameVersion,
        ownSubject: String?,
        itemId: Int,
        houseId: Int,
        commodityId: Int,
        locale: String,
    ): List<DestroyYieldRow> {
        val destroy = DestroyValueSql(gameVersion, ownSubject)
        return jdbcTemplate.query(
            """
            WITH ${destroy.ctes(houseId, commodityId)}
            SELECT y.*, p.price, p.price_source, p.capped, $DESTROY_RESULT_VALUE AS value,
                (${currentUnitPriceSql("$itemId", "$houseId", "$commodityId")}) AS buy_price, ${itemColumns(locale)}
            FROM destroy_yield y
                LEFT JOIN destroy_price p ON p.item_id = y.result_item_id
                ${itemJoin("y.result_item_id", gameVersion.id)}
            WHERE $DESTROY_ITEM_KEY = (${destroy.itemKeySql("$itemId")})
            ORDER BY y.pick, y.group_key, value DESC, y.result_item_id
            """.trimIndent(),
            { rs, _ ->
                DestroyYieldRow(
                    groupKey = rs.getString("group_key"),
                    source = rs.getString("source"),
                    pick = rs.getInt("pick"),
                    casts = rs.getInt("casts").takeUnless { rs.wasNull() },
                    inputs = rs.getInt("inputs").takeUnless { rs.wasNull() },
                    players = rs.getInt("players").takeUnless { rs.wasNull() },
                    resultItemId = rs.getInt("result_item_id"),
                    name = rs.getString("item_name"),
                    quality = rs.getString("item_quality"),
                    mediaUrl = rs.getString("item_media_url"),
                    perInput = rs.getDouble("per_input"),
                    chance = rs.getDouble("chance").takeUnless { rs.wasNull() },
                    price = rs.getLong("price").takeUnless { rs.wasNull() },
                    priceSource = rs.getString("price_source"),
                    priceCapped = rs.getBoolean("capped"),
                    value = rs.getDouble("value").takeUnless { rs.wasNull() },
                    buyPrice = rs.getLong("buy_price").takeUnless { rs.wasNull() },
                    dataBuild = rs.dataBuild(),
                )
            },
            *destroy.params.toTypedArray(),
        )
    }
}
