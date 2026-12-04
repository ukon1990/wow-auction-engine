package net.jonasmf.tradewright.desktop

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseSigningTest {
    @TempDir
    lateinit var temp: Path

    private val manifest = """{"version":"1.3.0","zip":"Tradewright-1.3.0.zip","sha256":"00","folders":["Tradewright"]}"""

    private fun updater(config: AppConfig = testConfig(temp)) = AddonUpdater(config, Downloader()) { false }

    private val manifestFile get() = temp.resolve("releases/releases/addons/manifest.json")

    @Test
    fun `verifies what openssl pkeyutl -sign -rawin produced (desktop scripts)`() {
        // From scripts/release-key.sh and scripts/sign-manifest.sh over the 7 bytes {"a":1}.
        val key =
            parsePublicKeyPem(
                "-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEA4o/26vgSSr86Uc+jObfsgIYHZkZ3CyFIqGyWfRD2Sys=\n-----END PUBLIC KEY-----\n",
            )
        val signature = "259Ki1fVPkWNO02+7umVQvI+gPrOifeXOoB5KJZHrQrPhVbH5h9rTGp0L+2CVH2JAuxLj9N06eBWfetGCnUyDA=="

        assertTrue(verifySignature(assertNotNull(key), """{"a":1}""".toByteArray(), signature.toByteArray()))
        assertFalse(verifySignature(key, """{"a":2}""".toByteArray(), signature.toByteArray()))
        assertFalse(verifySignature(key, """{"a":1}""".toByteArray(), "not base64!".toByteArray()))
    }

    @Test
    fun `the placeholder resource means no key`() {
        assertNull(parsePublicKeyPem("# Placeholder: run release-key.sh\n"))
    }

    @Test
    fun `uses a manifest only with a valid signature`() {
        writeSignedManifest(manifestFile, manifest)
        assertEquals("1.3.0", updater().checkLatest().version)

        Files.writeString(manifestFile, manifest.replace("1.3.0", "9.9.9"))
        assertEquals(409, assertFailsWith<BridgeException> { updater().checkLatest() }.code)

        Files.delete(manifestFile.resolveSibling("manifest.json.sig"))
        assertEquals(409, assertFailsWith<BridgeException> { updater().checkLatest() }.code)
    }

    @Test
    fun `refuses to downgrade the suite but reinstalls the same version`() {
        val zip = zipOf(mapOf("Tradewright/Tradewright_Mainline.toc" to "## Version: 1.3.0\n"))
        Files.write(manifestFile.resolveSibling("Tradewright-1.3.0.zip").also { Files.createDirectories(it.parent) }, zip)
        val sha256 = MessageDigest.getInstance("SHA-256").digest(zip).toHexString()
        writeSignedManifest(manifestFile, manifest.replace("\"00\"", "\"$sha256\""))
        val install = WowInstall(Flavour.RETAIL, temp.resolve("wow/_retail_"))
        val toc = install.addOns.resolve("Tradewright/Tradewright_Mainline.toc")
        Files.createDirectories(toc.parent)

        Files.writeString(toc, "## Version: 1.4.0\n")
        assertEquals(409, assertFailsWith<BridgeException> { updater().update(install) }.code)
        assertEquals("1.4.0", install.installedAddonVersion())

        Files.writeString(toc, "## Version: 1.3.0\n")
        assertEquals("1.3.0", updater().update(install))
    }

    @Test
    fun `without a release key no manifest is used`() {
        writeSignedManifest(manifestFile, manifest)
        val unsigned = updater(testConfig(temp).copy(addonReleaseKey = null))

        assertEquals(409, assertFailsWith<BridgeException> { unsigned.checkLatest() }.code)
        assertNull(unsigned.latest)
    }
}
