package net.jonasmf.auctionengine.gamedata

import net.jonasmf.auctionengine.admin.expansion.AdminExpansionRepository
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.gamedata.map.ItemPlaceRefs
import net.jonasmf.auctionengine.generated.model.ItemSources
import net.jonasmf.auctionengine.generated.model.ItemSourcesDroppedByInner
import net.jonasmf.auctionengine.generated.model.ItemSourcesDroppedByInner.SourceKind
import net.jonasmf.auctionengine.generated.model.ItemSourcesSoldByInner
import net.jonasmf.auctionengine.generated.model.ItemSourcesTaughtByInner
import net.jonasmf.auctionengine.media.repository.NpcPortraitRepository
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

/** Tradewright's loot sources: kills, pickpockets and gathering (skinning) are creatures; nodes and chests objects. */
private val NPC_SOURCES = setOf(SourceKind.KILL, SourceKind.PICKPOCKET, SourceKind.GATHER)

/** Where an item comes from, from players' contributed Tradewright data. Public. */
@Service
class ItemSourceService(
    private val repository: ItemSourceRepository,
    private val portraits: NpcPortraitRepository,
) {
    /** The NPCs and objects the item's [sources] places belong to. */
    fun placeRefs(
        itemId: Int,
        gameVersion: GameVersion,
        locale: String?,
    ): ItemPlaceRefs {
        val query = ItemSourceQuery(itemId, gameVersion.id, localeColumn(locale))
        val names = repository.itemNames(itemId, query.gameVersionId, query.locale)
        return placeRefs(repository.soldBy(query), repository.taughtBy(query, names), repository.droppedBy(query))
    }

    fun sources(
        itemId: Int,
        gameVersion: String,
        locale: String?,
    ): ItemSources {
        val query = ItemSourceQuery(itemId, contributedGameVersion(gameVersion).id, localeColumn(locale))
        val names = repository.itemNames(itemId, query.gameVersionId, query.locale)
        val soldBy = repository.soldBy(query)
        val droppedBy = repository.droppedBy(query)
        val taughtBy = repository.taughtBy(query, names)
        val (npcIds, objectIds) = placeRefs(soldBy, taughtBy, droppedBy)
        val (name, quality, mediaUrl) = repository.item(query)
        val portraitUrls = portraits.urls(query.gameVersionId, npcIds)
        return ItemSources(
            contributors = repository.contributors(query, names),
            soldBy = soldBy.map { it.copy(npcPortraitUrl = portraitUrls[it.npcId]) },
            droppedBy =
                droppedBy.map {
                    if (it.sourceKind in NPC_SOURCES) it.copy(sourcePortraitUrl = portraitUrls[it.sourceId]) else it
                },
            salvage = repository.salvage(query),
            taughtBy = taughtBy.map { it.copy(npcPortraitUrl = portraitUrls[it.npcId]) },
            places = repository.places(query.gameVersionId, npcIds, objectIds),
            name = name,
            quality = quality,
            mediaUrl = mediaUrl,
        )
    }
}

/** The NPCs and objects whose places [ItemSourceService.sources] lists: vendors, trainers and what drops the item. */
private fun placeRefs(
    soldBy: List<ItemSourcesSoldByInner>,
    taughtBy: List<ItemSourcesTaughtByInner>,
    droppedBy: List<ItemSourcesDroppedByInner>,
): ItemPlaceRefs =
    ItemPlaceRefs(
        (soldBy.map { it.npcId } + taughtBy.map { it.npcId }.filter { it > 0 } + droppedBy.filter { it.sourceKind in NPC_SOURCES }.map { it.sourceId })
            .toSet(),
        droppedBy.filter { it.sourceKind == SourceKind.OBJECT }.map { it.sourceId }.toSet(),
    )

/** Retail or Forever, the versions Tradewright contributes for; anything else is a 400. */
internal fun contributedGameVersion(code: String): GameVersion =
    GameVersion.fromCode(code)?.takeIf { it != GameVersion.CLASSIC }
        ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported game version")

/** The `locale` table column for [locale] (`en_US`, `enUS`), else for the request's Accept-Language. */
internal fun localeColumn(locale: String?): String =
    AdminExpansionRepository.resolveLocaleColumnSuffix(locale ?: LocaleContextHolder.getLocale().toString())
