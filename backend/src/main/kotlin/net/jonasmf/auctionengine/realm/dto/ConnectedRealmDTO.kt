package net.jonasmf.auctionengine.realm.dto

import com.fasterxml.jackson.annotation.JsonProperty
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.constant.RealmPopulation
import net.jonasmf.auctionengine.constant.RealmStatus
import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.dbo.rds.realm.AuctionHouse
import net.jonasmf.auctionengine.dbo.rds.realm.ConnectedRealm
import net.jonasmf.auctionengine.integration.blizzard.dto.Href
import net.jonasmf.auctionengine.locale.LocaleTypeValue
import java.time.Instant

data class ConnectedRealmDTO(
    val id: Int,
    @JsonProperty("has_queue")
    val hasQueue: Boolean,
    val status: LocaleTypeValue<RealmStatus>,
    val population: LocaleTypeValue<RealmPopulation>,
    val realms: List<RealmDTO>,
    val auctions: Href,
) {
    fun toDBO(
        region: Region,
        gameVersion: GameVersion = GameVersion.RETAIL,
    ): ConnectedRealm =
        ConnectedRealm(
            id = id,
            gameVersion = gameVersion,
            realms = realms.map { it.toDBO(region, gameVersion) }.toMutableList(),
            auctionHouse =
                AuctionHouse(
                    connectedId = id,
                    region = region,
                    gameVersion = gameVersion,
                    lastModified = Instant.EPOCH,
                    lastRequested = null,
                    nextUpdate = Instant.EPOCH,
                    lowestDelay = 0,
                    avgDelay = 0,
                    highestDelay = 0,
                    updateAttempts = 0,
                ),
        )
}
