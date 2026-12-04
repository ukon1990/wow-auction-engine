package net.jonasmf.tradewright.desktop

import dev.datlag.kcef.KCEFClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.browser.CefMessageRouter
import org.cef.callback.CefQueryCallback
import org.cef.handler.CefLifeSpanHandlerAdapter
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.handler.CefMessageRouterHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.network.CefRequest
import java.awt.Desktop
import java.net.URI
import java.util.logging.Logger

private const val QUERY = "tradewrightQuery"

private val PAGE_API =
    """
    (function () {
      if (window.tradewrightApp) return;
      const query = window.$QUERY;
      window.tradewrightApp = Object.freeze({
        request: (args) => new Promise((resolve, reject) =>
          query({ request: JSON.stringify(args), onSuccess: (r) => resolve(JSON.parse(r)),
                  onFailure: (code, message) => reject(Object.assign(new Error(message), { code })) }))
      });
      window.dispatchEvent(new CustomEvent('tradewright-app', { detail: { type: 'ready' } }));
    })();
    """.trimIndent()

private val log = Logger.getLogger("AppBridge")

/**
 * Gives pages on [allowedOrigin] `window.tradewrightApp.request({ command, ... })` (a Promise) and pushes events as
 * `tradewright-app` DOM events. Answers go through CEF's message router, which carries even 80 MB SavedVariables.
 */
class AppBridge(
    private val commands: BridgeCommands,
    private val allowedOrigin: String,
    private val authHost: String,
    private val scope: CoroutineScope,
) {
    @Volatile
    private var browser: CefBrowser? = null

    fun install(client: KCEFClient) {
        val router = CefMessageRouter.create(CefMessageRouter.CefMessageRouterConfig(QUERY, "${QUERY}Cancel"))
        router.addHandler(QueryHandler(), true)
        client.addMessageRouter(router)
        client.addLoadHandler(
            object : CefLoadHandlerAdapter() {
                override fun onLoadEnd(
                    browser: CefBrowser,
                    frame: CefFrame,
                    httpStatusCode: Int,
                ) {
                    if (frame.isMain && isAllowedUrl(frame.url, allowedOrigin)) frame.executeJavaScript(PAGE_API, frame.url, 0)
                }
            },
        )
        // Never a second window: the site's own popups open in place, other sites in the system browser.
        client.addLifeSpanHandler(
            object : CefLifeSpanHandlerAdapter() {
                override fun onBeforePopup(
                    browser: CefBrowser,
                    frame: CefFrame?,
                    targetUrl: String?,
                    targetFrameName: String?,
                ): Boolean {
                    if (isAllowedUrl(targetUrl, allowedOrigin)) browser.loadURL(targetUrl) else openOutside(targetUrl)
                    return true
                }
            },
        )
        // The window shows only the site and the Cognito sign-in; other links open in the system browser.
        client.addRequestHandler(
            object : CefRequestHandlerAdapter() {
                override fun onBeforeBrowse(
                    browser: CefBrowser,
                    frame: CefFrame,
                    request: CefRequest,
                    userGesture: Boolean,
                    isRedirect: Boolean,
                ): Boolean {
                    if (!frame.isMain || isNavigationAllowed(request.url, allowedOrigin, authHost)) return false
                    openOutside(request.url)
                    return true
                }
            },
        )
    }

    private fun openOutside(url: String?) {
        if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
            scope.launch(Dispatchers.IO) { openInSystemBrowser(url) }
        } else {
            log.info("Blocked navigation to a non-web URL")
        }
    }

    fun attach(browser: CefBrowser) {
        this.browser = browser
    }

    /** Sends an event (`{ type, ... }`) to the page when it is on the site. */
    fun emit(detail: JsonObject) {
        val current = browser ?: return
        if (!isAllowedUrl(current.url, allowedOrigin)) return
        // JSON is valid JavaScript, so the detail goes in as a literal.
        current.executeJavaScript(
            "window.dispatchEvent(new CustomEvent('tradewright-app',{detail:$detail}))",
            current.url,
            0,
        )
    }

    private inner class QueryHandler : CefMessageRouterHandlerAdapter() {
        override fun onQuery(
            browser: CefBrowser,
            frame: CefFrame,
            queryId: Long,
            request: String,
            persistent: Boolean,
            callback: CefQueryCallback,
        ): Boolean {
            if (!isAllowedUrl(frame.url, allowedOrigin)) {
                callback.failure(403, "Forbidden")
                return true
            }
            scope.launch(Dispatchers.IO) {
                try {
                    callback.success(commands.handle(request))
                } catch (e: BridgeException) {
                    callback.failure(e.code, e.message ?: "Refused")
                } catch (e: Exception) {
                    log.warning("Bridge command failed: $e")
                    callback.failure(500, e.message ?: e.javaClass.simpleName)
                }
            }
            return true
        }
    }
}

private fun openInSystemBrowser(url: String) {
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
    runCatching {
        if (desktop?.isSupported(Desktop.Action.BROWSE) == true) desktop.browse(URI(url)) else ProcessBuilder("xdg-open", url).start()
    }.onFailure { log.warning("Could not open $url: $it") }
}
