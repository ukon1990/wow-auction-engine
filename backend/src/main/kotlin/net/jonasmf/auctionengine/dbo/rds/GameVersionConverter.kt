package net.jonasmf.auctionengine.dbo.rds

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter
import net.jonasmf.auctionengine.constant.GameVersion

/** Maps [GameVersion] to `game_version_id` (TINYINT UNSIGNED). */
@Converter(autoApply = true)
class GameVersionConverter : AttributeConverter<GameVersion, Byte> {
    override fun convertToDatabaseColumn(attribute: GameVersion): Byte = attribute.id.toByte()

    override fun convertToEntityAttribute(dbData: Byte): GameVersion = GameVersion.fromId(dbData.toInt())
}
