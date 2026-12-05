package net.jonasmf.tradewright.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.TrayState
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import dev.datlag.kcef.KCEF
import dev.datlag.kcef.KCEFBrowser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.cef.browser.CefRendering
import java.awt.SystemTray
import java.awt.Window as AwtWindow
import java.io.File
import java.nio.file.Path
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

private val osName = System.getProperty("os.name").lowercase()
private val isWindows = osName.startsWith("windows")
private val isMac = osName.startsWith("mac")

fun main(args: Array<String>) {
    val installation = currentInstallation()
    if (applyPendingPortableUpdate(installation, args)) exitProcess(0)
    val config = loadAppConfig(args = args.toList())
    createPrivateDirectory(config.home)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val hasTray = SystemTray.isSupported()
    val ui = WindowUi(hasTray)
    val core = AppCore(config, SettingsStore(config.settingsFile), installation, scope, ui)
    val bridge = AppBridge(BridgeCommands(core), config.siteOrigin, config.authHost, scope)
    core.onEvent = bridge::emit
    core.start()
    val icon = BitmapPainter(ImageIO.read(AppConfig::class.java.getResource("/tradewright-icon.png")).toComposeImageBitmap())

    application {
        var visible by remember { mutableStateOf(!(hasTray && HIDDEN_ARG in args)) }
        val quit = {
            core.stop()
            scope.cancel()
            KCEF.disposeBlocking()
            exitApplication()
        }
        val open: () -> Unit = {
            visible = true
            ui.window?.toFront()
        }
        core.onQuit = { SwingUtilities.invokeLater(quit) }
        val title = if (ui.signedIn) "Tradewright" else "Sign in to Tradewright"
        val statusLine = if (ui.signedIn) ui.trayStatus.ifEmpty { "Tradewright" } else "Sign in to Tradewright"
        if (hasTray) {
            // Clicking a notification fires the tray icon's action, which opens the window.
            Tray(icon = icon, state = ui.trayState, tooltip = statusLine, onAction = open) {
                Item(statusLine, enabled = false, onClick = {})
                Item("Open Tradewright", onClick = open)
                Item("Sync now", onClick = core::requestSync)
                Item("Check for updates", onClick = { scope.launch(Dispatchers.IO) { runCatching { core.checkUpdates() } } })
                Item("Quit", onClick = quit)
            }
        }
        // With closeToTray, closing hides the window; the updaters and the watcher keep running.
        val close = { if (hasTray && core.settings().closeToTray) visible = false else quit() }
        Window(onCloseRequest = close, visible = visible, title = title, icon = icon) {
            ui.window = window
            SiteView(config, core.startUrl(), bridge)
            ui.confirmRequest?.let { key(it) { ConfirmDialog(it) } }
        }
    }
}

/** Dialogs and tray notifications for [AppCore]; callers of [confirm] wait off the Swing thread for the answer. */
private class WindowUi(
    private val hasTray: Boolean,
) : DesktopUi {
    val trayState = TrayState()
    var signedIn by mutableStateOf(false)
    var trayStatus by mutableStateOf("")
    var window: AwtWindow? = null

    override fun pickFolder(): Path? = pickWowFolder()

    var confirmRequest by mutableStateOf<ConfirmRequest?>(null)

    /** Shows [ConfirmDialog] over the window and waits for the answer; one question at a time. */
    @Synchronized
    override fun confirm(
        message: String,
        confirmLabel: String,
    ): Boolean {
        check(!SwingUtilities.isEventDispatchThread()) { "confirm waits for the Swing thread" }
        val request = ConfirmRequest(message, confirmLabel)
        SwingUtilities.invokeLater { confirmRequest = request }
        return request.answer.get().also { SwingUtilities.invokeLater { confirmRequest = null } }
    }

    /** Without a tray the window is always open (closing it quits), so there is nothing to show. */
    override fun notify(
        title: String,
        body: String,
    ) {
        if (hasTray) trayState.sendNotification(Notification(title, body))
    }

    override fun sessionChanged(signedIn: Boolean) = SwingUtilities.invokeLater { this.signedIn = signedIn }

    override fun trayStatusChanged(text: String) = SwingUtilities.invokeLater { trayStatus = text }
}

private fun pickWowFolder(): Path? {
    var picked: Path? = null
    SwingUtilities.invokeAndWait {
        val chooser =
            JFileChooser().apply {
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                dialogTitle = "Choose your World of Warcraft folder"
            }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) picked = chooser.selectedFile.toPath()
    }
    return picked
}

@Composable
private fun SiteView(
    config: AppConfig,
    startUrl: String,
    bridge: AppBridge,
) {
    var status by remember { mutableStateOf("Preparing the browser…") }
    var browser by remember { mutableStateOf<KCEFBrowser?>(null) }
    val bundleDir = config.home.resolve("kcef-bundle").toFile()

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            KCEF.init(
                builder = {
                    installDir(bundleDir)
                    // The app window is an X11 (XWayland) window; on a Wayland desktop CEF would otherwise open
                    // its own native Wayland window next to it and leave the app window black.
                    // (KCEF's addArgs never reach the browser's command line; its app handler does.)
                    if (!isMac && !isWindows) appHandler(KCEF.AppHandler(arrayOf("--ozone-platform=x11")))
                    progress {
                        onDownloading { status = "Downloading the browser… ${it.toInt()} %" }
                        onInitialized { status = "Starting…" }
                    }
                    settings {
                        // Cookies live here; the site's session survives restarts, so users sign in once.
                        cachePath = config.home.resolve("kcef-cache").toString()
                        persistSessionCookies = true
                        // The helper and resources live in the downloaded bundle, not in the running JDK.
                        if (!isMac) {
                            browserSubProcessPath = File(bundleDir, "jcef_helper${if (isWindows) ".exe" else ""}").path
                            resourcesDirPath = bundleDir.path
                            localesDirPath = File(bundleDir, "locales").path
                        }
                        // Development only: lets tests drive the page over the DevTools protocol.
                        System.getenv("TRADEWRIGHT_DEBUG_PORT")?.toIntOrNull()?.let { remoteDebuggingPort = it }
                    }
                },
                onError = { status = "The browser failed to start: ${it?.message}" },
                onRestartRequired = { status = "Restart Tradewright to finish setting up the browser." },
            )
        }
        val client = KCEF.newClient()
        bridge.install(client)
        browser = client.createBrowser(startUrl,CefRendering.DEFAULT, false).also(bridge::attach)
    }

    val current = browser
    if (current == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(status) }
    } else {
        SwingPanel(factory = { current.uiComponent }, modifier = Modifier.fillMaxSize())
    }
}
