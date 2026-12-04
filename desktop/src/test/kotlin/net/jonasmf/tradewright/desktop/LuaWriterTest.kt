package net.jonasmf.tradewright.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LuaWriterTest {
    @TempDir
    lateinit var temp: Path

    private fun lua(json: String) = toLua(Json.parseToJsonElement(json))

    @Test
    fun `writes primitives`() {
        assertEquals("""{a=1,b=-2.5,c=true,d=false,e="x",f=1.0E21}""", lua("""{"a":1,"b":-2.5,"c":true,"d":false,"e":"x","f":1e21}"""))
    }

    @Test
    fun `refuses unquoted tokens that are not booleans or numbers`() {
        // kotlinx parses this as a non-string literal; written verbatim it would run when the game loads the file.
        assertEquals(400, assertFailsWith<BridgeException> { lua("""{"a":(function()os.exit(1)end)()}""") }.code)
        assertEquals(400, assertFailsWith<BridgeException> { lua("""{"a":NaN}""") }.code)
        assertEquals(400, assertFailsWith<BridgeException> { lua("""[os.exit]""") }.code)
    }

    @Test
    fun `escapes strings`() {
        val json = """"q \" b \\ n \n r \r t \t nul \u00001 del \u007f ünï ]]""""
        assertEquals(""""q \" b \\ n \n r \r t \009 nul \0001 del \127 ünï ]]"""", lua(json))
    }

    @Test
    fun `nests objects and arrays`() {
        assertEquals(
            """{characters={["Name-Realm"]={meta={level=80},professions={"Mining","Herbalism"}}},list={{1,2},{}},empty={}}""",
            lua("""{"characters":{"Name-Realm":{"meta":{"level":80},"professions":["Mining","Herbalism"]}},"list":[[1,2],[]],"empty":{}}"""),
        )
    }

    @Test
    fun `quotes keys that are not Lua names and keeps integer keys numeric`() {
        assertEquals(
            """{[12345]=1,[-3]=2,["007"]=3,["end"]=4,["a b"]=5,["1.5"]=6,["\""]=7,_ok=8,["12345678901234567"]=9}""",
            lua("""{"12345":1,"-3":2,"007":3,"end":4,"a b":5,"1.5":6,"\"":7,"_ok":8,"12345678901234567":9}"""),
        )
    }

    @Test
    fun `drops null object entries and keeps nil in lists`() {
        assertEquals("""{b={1,nil,3}}""", lua("""{"a":null,"b":[1,null,3]}"""))
    }

    @Test
    fun `fills big containers in pieces`() {
        val payload =
            buildJsonObject {
                putJsonObject("ledger") { putJsonArray("events") { repeat(LUA_CHUNK_SIZE + 1) { add(it) } } }
                put("small", 1)
            }
        val text = buildString { writeChunkedLua(payload, this, "Use(d)") }
        val lines = text.lines()

        assertEquals("do local d = {ledger={events={}},small=1}", lines[0])
        assertEquals(";(function(t)", lines[1])
        assertEquals("t[1]=0", lines[2])
        assertEquals("end)(d.ledger.events)", lines[LUA_CHUNK_SIZE + 2])
        assertEquals("t[501]=500", lines[LUA_CHUNK_SIZE + 4])
        assertEquals(listOf("Use(d)", "end", ""), lines.takeLast(3))
    }

    @Test
    fun `a personal file of 300,000 ledger events loads in Lua 5 1`() {
        assumeTrue(lua51Available(), "lua5.1 is not on PATH; skipping the load test")
        val payload =
            buildJsonObject {
                putJsonObject("characters") { putJsonObject("Name-Realm") { putJsonObject("meta") { put("level", 80) } } }
                putJsonObject("ledger") {
                    putJsonArray("events") {
                        repeat(300_000) { index ->
                            addJsonObject {
                                put("t", 1_700_000_000 + index)
                                put("item", 100_000 + index)
                                put("kind", "sale")
                                put("price", index * 10.5)
                            }
                        }
                    }
                    putJsonObject("income") { repeat(2_000) { put((20_000 + it).toString(), it) } }
                }
            }
        val install = WowInstall(Flavour.RETAIL, temp.resolve("_retail_"))
        Files.createDirectories(install.dataAddon)
        writePersonalFile(install, 1_700_000_000, payload)

        val script =
            """
            TradewrightData = { Load = function(kind, gv, at, d)
              local e = d.ledger.events
              print(kind, gv, at, #e, e[1].t, e[300000].item, e[300000].price, d.ledger.income[21999], d.characters["Name-Realm"].meta.level)
            end }
            dofile(arg[1])
            """.trimIndent()
        val output = runLua(script, install.dataAddon.resolve(PERSONAL_FILE))

        assertEquals("personal\tretail\t1700000000\t300000\t1700000000\t399999\t3149989.5\t1999\t80", output)
    }

    private fun lua51Available() = runCatching { ProcessBuilder("lua5.1", "-v").start().waitFor() == 0 }.getOrDefault(false)

    private fun runLua(
        script: String,
        file: Path,
    ): String {
        val scriptFile = Files.writeString(temp.resolve("run.lua"), script)
        val process = ProcessBuilder("lua5.1", scriptFile.toString(), file.toString()).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        check(process.waitFor() == 0) { output }
        return output
    }
}
