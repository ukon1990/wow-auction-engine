package net.jonasmf.tradewright.desktop

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A WoW folder with a retail install (one account with Tradewright.lua), a Forever and a Classic install. */
fun fakeWowFolder(root: Path): Path {
    val wow = root.resolve("World of Warcraft")
    val retailSv = wow.resolve("_retail_/WTF/Account/ACCOUNT#1/SavedVariables")
    Files.createDirectories(retailSv)
    Files.writeString(retailSv.resolve("Tradewright.lua"), "TradewrightDB = {}\n")
    Files.writeString(retailSv.resolve("Other.lua"), "Other = {}\n")
    Files.createDirectories(wow.resolve("_retail_/WTF/Account/SavedVariables"))
    Files.createDirectories(wow.resolve("_retail_/Interface/AddOns"))
    Files.createDirectories(wow.resolve("_forever_/WTF/Account/FOREVER/SavedVariables"))
    Files.createDirectories(wow.resolve("_classic_/WTF/Account/CLASSIC"))
    return wow
}

/** [wow] as the folder of every game version. */
fun allFolders(wow: Path): Map<String, String> = Flavour.entries.associate { it.gameVersion to wow.toString() }

val testKeyPair: KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

fun testConfig(
    home: Path,
    dataBase: Path = home.resolve("remote"),
) = AppConfig(
    home = home,
    siteUrl = "https://tw.example.net/en",
    releasesBase = home.resolve("releases").toUri(),
    dataBases = REGIONS.associateWith { dataBase.toUri() },
    appVersion = "0.1.0",
    appReleaseKey = testKeyPair.public,
    addonReleaseKey = testKeyPair.public,
)

/** Writes [json] to [file] with a `.sig` by [testKeyPair]. */
fun writeSignedManifest(
    file: Path,
    json: String,
) {
    Files.createDirectories(file.parent)
    Files.writeString(file, json)
    val signature =
        Signature.getInstance("Ed25519").run {
            initSign(testKeyPair.private)
            update(json.toByteArray())
            sign()
        }
    Files.writeString(file.resolveSibling("${file.fileName}.sig"), Base64.getEncoder().encodeToString(signature))
}

/** Answers dialogs with [agree] and records what the core asked and showed. */
class FakeUi(
    var agree: Boolean = true,
) : DesktopUi {
    val confirmations = mutableListOf<String>()
    val notifications = mutableListOf<Pair<String, String>>()
    val trayStatuses = mutableListOf<String>()

    override fun trayStatusChanged(text: String) {
        trayStatuses += text
    }

    override fun pickFolder(): Path? = null

    override fun confirm(
        message: String,
        confirmLabel: String,
    ): Boolean = agree.also { confirmations += message }

    override fun notify(
        title: String,
        body: String,
    ) {
        notifications += title to body
    }
}

fun zipOf(entries: Map<String, String>): ByteArray =
    ByteArrayOutputStream()
        .also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                entries.forEach { (name, content) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray())
                    zip.closeEntry()
                }
            }
        }.toByteArray()

fun gzip(text: String): ByteArray =
    ByteArrayOutputStream().also { bytes -> GZIPOutputStream(bytes).use { it.write(text.toByteArray()) } }.toByteArray()
