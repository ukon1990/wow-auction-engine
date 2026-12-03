package net.jonasmf.auctionengine.gamedata.map

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

private val ART = MapArt(1002, 668, 256, 256, emptyList())

private fun assignment(
    uiMapId: Int,
    mapId: Int,
    ui: List<Double>,
    region: List<Double>,
) = MapAssignment(uiMapId, mapId, 0, 0, ui[0] to ui[1], ui[2] to ui[3], region[0], region[1], region[2], region[3])

private fun tables(
    uiMaps: List<UiMapRow>,
    assignments: List<MapAssignment>,
    links: Map<Pair<Int, Int>, Rect> = emptyMap(),
) = GameMapTables(
    "build",
    uiMaps.associateBy { it.id },
    assignments.groupBy { it.uiMapId },
    mapOf(0 to 1, 1 to 2),
    uiMaps.filter { it.type < 2 }.associate { it.id to ART },
    links = links,
)

/** Rows of the retail client tables: Azeroth on the cosmic map by a map link, Eastern Kingdoms on Azeroth squeezed. */
private val retail =
    tables(
        listOf(
            UiMapRow(946, "Cosmic", 0, 0),
            UiMapRow(947, "Azeroth", 946, 1),
            UiMapRow(12, "Kalimdor", 947, 2),
            UiMapRow(13, "Eastern Kingdoms", 947, 2),
            UiMapRow(2537, "Quel'Thalas", 13, 2),
            UiMapRow(2395, "Eversong Woods", 2537, 3),
        ),
        listOf(
            assignment(12, 1, listOf(0.0, 0.0, 1.0, 1.0), listOf(-12223.96, -19733.2, 12309.24, 17066.6)),
            assignment(13, 0, listOf(0.0, 0.0, 1.0, 1.0), listOf(-15368.8, -22666.7, 12372.9, 18945.8)),
            assignment(947, 0, listOf(0.775, 0.279, 0.995, 0.73), listOf(-15058.0, -14456.0, 12538.0, 8475.0)),
            assignment(947, 1, listOf(0.071, 0.304, 0.284, 0.7874), listOf(-12800.0, -9600.0, 12266.7, 6933.3)),
            assignment(2537, 0, listOf(0.0, 0.0, 1.0, 1.0), listOf(2189.58, -15875.0, 12479.2, -441.67)),
            assignment(2395, 0, listOf(0.0, 0.0, 1.0, 1.0), listOf(3887.5, -9270.83, 10164.6, 143.75)),
        ),
        mapOf((946 to 947) to Rect(0.348, 0.25, 0.68, 0.745)),
    )

/** Rows of the WoW Forever client tables: both continents on Azeroth, the root. */
private val forever =
    tables(
        listOf(UiMapRow(947, "Azeroth", 0, 1), UiMapRow(1414, "Kalimdor", 947, 2), UiMapRow(1415, "Eastern Kingdoms", 947, 2)),
        listOf(
            assignment(1414, 1, listOf(0.0, 0.0, 1.0, 1.0), listOf(-11733.3, -19733.21, 12799.9, 17066.6)),
            assignment(1415, 0, listOf(0.0, 0.0, 1.0, 1.0), listOf(-16000.0, -19199.9, 7466.6, 16000.0)),
            assignment(947, 1, listOf(0.0399, 0.0855, 0.4083, 0.9234), listOf(-12800.0, -9600.0, 12266.7, 6933.3)),
            assignment(947, 0, listOf(0.5505, 0.0994, 0.8966, 0.8691), listOf(-16000.0, -7466.7, 6933.3, 8000.0)),
        ),
    )

class GameMapTablesTest {
    @ParameterizedTest
    @MethodSource("versions")
    fun `every map's rectangle on the root has the shape of its picture`(tables: GameMapTables) {
        val rootShape = tables.shape(tables.rootId)

        tables.uiMaps.keys.filter { tables.hasPicture(it) }.forEach { id ->
            val rect = tables.rootRect(id)!!
            assertThat(rect.width * rootShape / rect.height).describedAs("map $id").isCloseTo(tables.shape(id), within(1e-6))
        }
    }

    @ParameterizedTest
    @MethodSource("continents")
    fun `continents keep their middle and width on the root`(
        tables: GameMapTables,
        continent: Int,
        expected: List<Double>,
    ) {
        val rect = tables.rootRect(continent)!!

        assertThat(doubleArrayOf(rect.x0, rect.y0, rect.x1, rect.y1)).containsExactly(expected.toDoubleArray(), within(1e-3))
    }

    companion object {
        @JvmStatic
        fun versions() = listOf(retail, forever)

        @JvmStatic
        fun continents() =
            listOf(
                arrayOf(retail, 13, listOf(0.5719, 0.4340, 0.7045, 0.5666)),
                arrayOf(forever, 1414, listOf(-0.1859, 0.0677, 0.6341, 0.8877)),
            )
    }
}
