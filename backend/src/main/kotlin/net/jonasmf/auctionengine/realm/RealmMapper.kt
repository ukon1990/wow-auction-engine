package net.jonasmf.auctionengine.realm

import net.jonasmf.auctionengine.constant.Region
import net.jonasmf.auctionengine.generated.model.Realm
import net.jonasmf.auctionengine.dbo.rds.realm.Realm as RealmDbo
import net.jonasmf.auctionengine.domain.realm.Realm as RealmDomain

fun RealmDomain.toDbo() =
    RealmDbo(
        id = id,
        locale = locale,
        name = name,
        slug = slug,
        category = category,
        gameVersion = gameVersion,
        region = region.toDbo(),
        timezone = timezone,
    )

fun RealmDbo.toDomain() =
    RealmDomain(
        id = id,
        locale = locale,
        name = name,
        slug = slug,
        category = category,
        gameVersion = gameVersion,
        region = region.toDomain(),
        timezone = timezone,
    )

fun RealmDomain.toDto() =
    Realm(
        locale = locale.value,
        name = name,
        slug = slug,
        category = category,
        region = Region.toDto(region.type),
        timezone = timezone,
        gameVersion = Realm.GameVersion.forValue(gameVersion.code),
    )
