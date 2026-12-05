package net.jonasmf.auctionengine.gamedata.map

import io.mockk.every
import io.mockk.mockk
import net.jonasmf.auctionengine.constant.GameVersion
import net.jonasmf.auctionengine.generated.model.GameMap
import net.jonasmf.auctionengine.generated.model.MapFloor
import net.jonasmf.auctionengine.generated.model.MapRect
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.time.Clock

class GameMapCatalogTest {
    private val files = FakeGameFiles()
    private val catalog = GameMapCatalog(files, Clock.systemUTC())
    private val builder = MapPictureBuilder(catalog, files)
    private val pictures =
        mockk<MapPictureService> {
            every { shownMaps(any(), any()) } returns emptySet()
            every { sizes(any(), any(), any()) } returns emptyMap()
            every { buildStatus(any(), any(), any()) } returns null
        }

    @Test
    fun `maps come with their parent chain, local names and place on the parent`() {
        val maps = GameMapService(catalog, pictures).maps("retail", listOf(10), "de_DE")

        assertThat(maps.map { it.id to it.name }).containsExactly(10 to "Zone DE", 1 to "Continent", 946 to "Cosmic")
        val zone = maps.first()
        assertThat(zone.type).isEqualTo(GameMap.Type.ZONE)
        assertThat(zone.parentId).isEqualTo(1)
        assertThat(zone.hasPicture).isTrue()
        val inParent = zone.inParent!!
        assertThat(doubleArrayOf(inParent.x0, inParent.y0, inParent.x1, inParent.y1))
            .containsExactly(doubleArrayOf(0.25, 0.25, 0.5, 0.5), within(1e-4))
        assertThat(GameMapService(catalog, pictures).maps("retail", listOf(12, 999), null).map { it.id to it.hasPicture })
            .containsExactly(12 to false, 10 to true, 1 to true, 946 to false)
    }

    @Test
    fun `the atlas places every map on the root through its parents, and dungeons by their entrance`() {
        val atlas = GameMapService(catalog, pictures).atlas("retail", mapOf(10 to 3, 12 to 2), null)

        assertThat(atlas.rootId).isEqualTo(946)
        val maps = atlas.maps.associateBy { it.id }
        assertThat(maps.keys).containsExactly(1, 10, 12, 13, 946)
        assertThat(maps.getValue(946).rect).isEqualTo(MapRect(0.0, 0.0, 1.0, 1.0))
        // The first of the continent's links wins, narrowed to the square continent on the 3:2 root.
        val continent = maps.getValue(1).rect!!
        assertThat(doubleArrayOf(continent.x0, continent.y0, continent.x1, continent.y1))
            .containsExactly(doubleArrayOf(7 / 12.0, 0.25, 11 / 12.0, 0.75), within(1e-4))
        val zone = maps.getValue(10).rect!!
        assertThat(doubleArrayOf(zone.x0, zone.y0, zone.x1, zone.y1)).containsExactly(doubleArrayOf(2 / 3.0, 0.375, 0.75, 0.5), within(1e-4))
        assertThat(maps.getValue(10).entrance).isNull()
        val dungeon = maps.getValue(12)
        assertThat(dungeon.rect).isNull()
        assertThat(doubleArrayOf(dungeon.entrance!!.x, dungeon.entrance!!.y)).containsExactly(doubleArrayOf(0.6875, 0.4375), within(1e-4))
        assertThat(dungeon.floor).isEqualTo(MapFloor(7, 1, "Upper"))
        assertThat(maps.getValue(13).floor).isEqualTo(MapFloor(7, 2, "Lower"))
        assertThat(atlas.maps.map { Triple(it.id, it.places, it.totalPlaces) })
            .containsExactly(Triple(1, 0, 5), Triple(10, 3, 5), Triple(12, 2, 2), Triple(13, 0, 0), Triple(946, 0, 5))
    }

    @Test
    fun `maps cut from minimap tiles name their game map, so a zone on its continent's map is drawn by the continent`() {
        val maps = GameMapService(catalog, pictures).atlas("retail", mapOf(10 to 3, 12 to 2), null).maps

        assertThat(maps.associate { it.id to it.minimapMapId }).isEqualTo(mapOf(1 to 0, 10 to 0, 12 to null, 13 to null, 946 to null))
    }

    @Test
    fun `an optional table whose columns changed turns off only its part`() {
        val renamed = GameMapCatalog(FakeGameFiles(replaced = mapOf("UiMapLink" to "ID,ParentID,ChildID\n1,946,1\n")), Clock.systemUTC())

        val maps = GameMapService(renamed, pictures).atlas("retail", mapOf(12 to 1), null).maps.associateBy { it.id }

        assertThat(maps.getValue(1).rect).isNull()
        assertThat(maps.getValue(12).floor).isEqualTo(MapFloor(7, 1, "Upper"))
    }

    @Test
    fun `without links, floors or a dungeon journal (WoW Forever) those parts are left out`() {
        val forever =
            GameMapCatalog(FakeGameFiles(missing = setOf("UiMapLink", "UiMapGroupMember", "JournalInstance", "JournalInstanceEntrance")), Clock.systemUTC())

        val maps = GameMapService(forever, pictures).atlas("retail", mapOf(12 to 1), null).maps.associateBy { it.id }

        assertThat(maps.keys).containsExactly(1, 10, 12, 946)
        assertThat(maps.getValue(946).rect).isEqualTo(MapRect(0.0, 0.0, 1.0, 1.0))
        assertThat(maps.filterKeys { it != 946 }.values.map { it.rect }).containsOnlyNulls()
        assertThat(maps.values.map { it.entrance to it.floor }).containsOnly(null to null)
    }

    @Test
    fun `the root is the parentless map of the highest kind`() {
        val world =
            GameMapTables(
                "build",
                listOf(UiMapRow(947, "Azeroth", 0, 1), UiMapRow(1463, "Eastern Kingdoms", 0, 2), UiMapRow(1415, "Eastern Kingdoms", 947, 2))
                    .associateBy { it.id },
                emptyMap(),
                emptyMap(),
                emptyMap(),
            )

        assertThat(world.rootId).isEqualTo(947)
        assertThat(world.rootRect(1463)).isNull()
        assertThat(catalog.tables(GameVersion.RETAIL)!!.rootId).isEqualTo(946)
    }

    @Test
    fun `an open-world map is cut from its continent's minimap tiles`() {
        val picture = build(10)!!

        assertThat(picture.width to picture.height).isEqualTo(4 to 4)
        assertThat(picture.getRGB(2, 2) shr 16 and 0xFF).isGreaterThan(200)
    }

    @Test
    fun `a cave uses its map art cut to the layer size`() {
        val picture = build(11)!!

        assertThat(picture.width to picture.height).isEqualTo(6 to 4)
        assertThat(picture.getRGB(5, 2) and 0xFF).isGreaterThan(200)
    }

    @Test
    fun `a map without tiles or art has no picture`() {
        assertThat(build(12)).isNull()
        assertThat(build(999)).isNull()
        assertThat(build(946)).isNull()
    }

    @Test
    fun `continents cut from minimap tiles are large whatever their size, zones and caves are not`() {
        val tables = catalog.tables(GameVersion.RETAIL)!!

        assertThat(listOf(946, 1, 10, 11).filter { tables.isLarge(it) }).containsExactly(1)
    }

    @Test
    fun `a continent's tile list is read once per build`() {
        build(10)
        build(1)

        assertThat(files.fetched.count { it == WDT }).isEqualTo(1)
    }

    private fun build(uiMapId: Int): BufferedImage? {
        val tables = catalog.tables(GameVersion.RETAIL)!!
        return builder.plan(GameVersion.RETAIL, tables, uiMapId)?.let { builder.render(it, tables) {} }?.preview
    }
}
