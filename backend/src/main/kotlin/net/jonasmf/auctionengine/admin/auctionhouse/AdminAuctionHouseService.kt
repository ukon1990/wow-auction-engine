package net.jonasmf.auctionengine.admin.auctionhouse

import net.jonasmf.auctionengine.admin.auctionhouse.AdminAuctionHousePageSortBy
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.admin.auctionhouse.toAuctionHouseDomain
import net.jonasmf.auctionengine.domain.realm.AuctionHouse
import net.jonasmf.auctionengine.generated.model.UpdateAuctionHouse
import net.jonasmf.auctionengine.realm.toDomain
import net.jonasmf.auctionengine.admin.auctionhouse.AdminAuctionHouseJdbcRepository
import net.jonasmf.auctionengine.admin.auctionhouse.AdminAuctionHouseRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service

@Service
class AdminAuctionHouseService(
    val repository: AdminAuctionHouseRepository,
    val jdbcRepository: AdminAuctionHouseJdbcRepository,
) {
    val logger = LoggerFactory.getLogger(AdminAuctionHouseService::class.java)

    fun getById(
        id: Int,
        gameVersion: GameVersion,
    ): AuctionHouse? {
        val house = repository.findByConnectedRealmId(id, gameVersion.id)
        return house?.toDomain()
    }

    fun update(
        id: Int,
        gameVersion: GameVersion,
        auctionHouse: UpdateAuctionHouse,
    ): AuctionHouse? {
        jdbcRepository.update(id, gameVersion, auctionHouse)
        return getById(id, gameVersion)
    }

    fun search(
        gameVersion: GameVersion,
        page: Int,
        limit: Int,
        sortBy: AdminAuctionHousePageSortBy,
        sortDirection: Sort.Direction,
    ): Pair<List<AuctionHouse>, Long> {
        // The id tie-break keeps pages stable; houses are paged after grouping their realm rows, in sort order.
        val sorting = Sort.by(sortDirection, sortBy.value).and(Sort.by("auction_house_id"))
        val houses =
            repository
                .findAllWithQuery(gameVersion.id, sorting)
                .groupBy { row -> row.auctionHouseId }
                .values
        val offset = minOf(page.toLong() * limit, houses.size.toLong()).toInt()
        val items = houses.drop(offset).take(limit).map { rows -> rows.first().toAuctionHouseDomain(rows) }
        return Pair(items, houses.size.toLong())
    }
}
