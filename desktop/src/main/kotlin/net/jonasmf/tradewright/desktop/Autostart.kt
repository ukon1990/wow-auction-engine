package net.jonasmf.tradewright.desktop

import java.nio.file.Files
import java.nio.file.Path

/** Started by the system at login: the window stays in the tray. */
const val HIDDEN_ARG = "--hidden"

private const val RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
private const val AGENT_LABEL = "net.jonasmf.tradewright"

/** Adds or removes the app from the system's login items (Windows Run key, XDG autostart, macOS LaunchAgent). */
fun setStartWithSystem(
    enabled: Boolean,
    installation: Installation,
    home: Path = Path.of(System.getProperty("user.home")),
) {
    val launcher = installation.launcher.toString()
    when (installation.kind) {
        InstallKind.DEVELOPMENT -> Unit
        InstallKind.WINDOWS ->
            if (enabled) {
                run("reg", "add", RUN_KEY, "/v", "Tradewright", "/t", "REG_SZ", "/d", "\"$launcher\" $HIDDEN_ARG", "/f")
            } else {
                run("reg", "delete", RUN_KEY, "/v", "Tradewright", "/f")
            }
        InstallKind.MACOS ->
            writeOrDelete(home.resolve("Library/LaunchAgents/$AGENT_LABEL.plist"), enabled.then { launchAgent(launcher) })
        InstallKind.LINUX_DEB, InstallKind.LINUX_PORTABLE -> {
            val config = System.getenv("XDG_CONFIG_HOME")?.let(Path::of) ?: home.resolve(".config")
            writeOrDelete(config.resolve("autostart/tradewright.desktop"), enabled.then { desktopEntry(launcher) })
        }
    }
}

private fun <T> Boolean.then(value: () -> T): T? = if (this) value() else null

private fun writeOrDelete(
    file: Path,
    content: String?,
) {
    if (content == null) {
        Files.deleteIfExists(file)
    } else {
        writeAtomically(file, content.toByteArray())
    }
}

private fun run(vararg command: String) {
    ProcessBuilder(*command).start().waitFor()
}

fun desktopEntry(launcher: String): String =
    """
    [Desktop Entry]
    Type=Application
    Name=Tradewright
    Exec="${launcher.replace("\"", "\\\"")}" $HIDDEN_ARG
    X-GNOME-Autostart-enabled=true
    """.trimIndent() + "\n"

private fun launchAgent(launcher: String): String {
    val escaped = launcher.replace("&", "&amp;").replace("<", "&lt;")
    return """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
          <key>Label</key><string>$AGENT_LABEL</string>
          <key>ProgramArguments</key><array><string>$escaped</string><string>$HIDDEN_ARG</string></array>
          <key>RunAtLoad</key><true/>
        </dict>
        </plist>
        """.trimIndent() + "\n"
}
