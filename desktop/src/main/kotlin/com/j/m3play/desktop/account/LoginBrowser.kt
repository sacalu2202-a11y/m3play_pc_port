package com.j.m3play.desktop.account

import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.friwi.jcefmaven.CefAppBuilder
import me.friwi.jcefmaven.EnumProgress
import me.friwi.jcefmaven.MavenCefAppHandlerAdapter
import org.cef.CefApp
import org.cef.CefClient
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.callback.CefCookieVisitor
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.misc.BoolRef
import org.cef.network.CefCookie
import org.cef.network.CefCookieManager
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.BorderFactory
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JProgressBar
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * Fereastra de login Google, cu un Chromium incorporat (JCEF).
 * La prima folosire descarca Chromium (~100 MB) in folderul de date al aplicatiei.
 */
object LoginBrowser {
    private const val TAG = "LoginBrowser"
    const val LOGIN_URL = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"
    private const val DATA_PREFIX = "M3DATA:"

    @Volatile private var cefApp: CefApp? = null
    private val lock = Any()
    private var frame: JFrame? = null

    val installDir get() = AppPaths.dataDir.resolve("jcef")

    /** Randare „offscreen” (OSR): folosita daca M3PLAY_CEF_OSR=1. */
    val useOsr: Boolean get() = System.getenv("M3PLAY_CEF_OSR") == "1"

    /** Porneste (si la nevoie descarca) Chromium. Blocant — apeleaza-l pe un fir separat. */
    fun ensureCef(onProgress: (String, Float) -> Unit): CefApp = synchronized(lock) {
        cefApp?.let { return it }
        val builder = CefAppBuilder()
        builder.setInstallDir(installDir)
        builder.setProgressHandler { state, percent ->
            val text = when (state) {
                EnumProgress.LOCATING -> "Caut componentele browserului…"
                EnumProgress.DOWNLOADING -> "Descarc browserul pentru login (o singură dată)…"
                EnumProgress.EXTRACTING -> "Dezarhivez…"
                EnumProgress.INSTALL -> "Instalez…"
                EnumProgress.INITIALIZING -> "Pornesc browserul…"
                EnumProgress.INITIALIZED -> "Gata"
                else -> state.name
            }
            onProgress(text, percent)
        }
        builder.cefSettings.windowless_rendering_enabled = useOsr
        // argumente suplimentare pentru Chromium (ex. pentru depanare: M3PLAY_CEF_ARGS="--disable-gpu")
        System.getenv("M3PLAY_CEF_ARGS")?.split(' ')?.filter { it.isNotBlank() }?.let { builder.addJcefArgs(*it.toTypedArray()) }
        builder.cefSettings.root_cache_path = AppPaths.dataDir.resolve("jcef-profile").absolutePath
        builder.cefSettings.cache_path = AppPaths.dataDir.resolve("jcef-profile").resolve("default").absolutePath
        builder.cefSettings.persist_session_cookies = true
        builder.cefSettings.log_severity = org.cef.CefSettings.LogSeverity.LOGSEVERITY_DISABLE
        builder.setAppHandler(object : MavenCefAppHandlerAdapter() {})
        val app = builder.build()
        cefApp = app
        Log.i(TAG, "JCEF pornit: ${app.version}")
        app
    }

    val isInitialized: Boolean get() = cefApp != null

    fun dispose() {
        runCatching { cefApp?.dispose() }
        cefApp = null
    }

    fun clearCookies() {
        if (cefApp == null) return
        runCatching { CefCookieManager.getGlobalManager()?.deleteCookies("", "") }
    }

    /** Deschide fereastra de login. [onResult] primeste true daca s-a conectat. */
    fun open(onResult: (Boolean) -> Unit) {
        SwingUtilities.invokeLater {
            frame?.let { it.toFront(); return@invokeLater }
            val f = JFrame("Conectare la YouTube Music — M3Play")
            frame = f
            f.defaultCloseOperation = JFrame.DISPOSE_ON_CLOSE
            f.size = Dimension(520, 720)
            f.setLocationRelativeTo(null)

            val status = JLabel("Pregătesc browserul…", SwingConstants.CENTER)
            val bar = JProgressBar(0, 100).apply { isIndeterminate = true }
            val loading = JPanel(BorderLayout(0, 12)).apply {
                border = BorderFactory.createEmptyBorder(200, 40, 200, 40)
                add(status, BorderLayout.CENTER)
                add(bar, BorderLayout.SOUTH)
            }
            f.contentPane.add(loading, BorderLayout.CENTER)
            f.isVisible = true

            var finished = false
            var client: CefClient? = null
            var browser: CefBrowser? = null

            fun finish(success: Boolean) {
                if (finished) return
                finished = true
                SwingUtilities.invokeLater {
                    runCatching { browser?.close(true) }
                    runCatching { client?.dispose() }
                    f.dispose()
                    frame = null
                    onResult(success)
                }
            }

            f.addWindowListener(object : WindowAdapter() {
                override fun windowClosed(e: WindowEvent?) {
                    frame = null
                    if (!finished) {
                        finished = true
                        runCatching { browser?.close(true) }
                        runCatching { client?.dispose() }
                        onResult(false)
                    }
                }
            })

            thread(name = "jcef-init", isDaemon = true) {
                val app = try {
                    ensureCef { text, percent ->
                        SwingUtilities.invokeLater {
                            status.text = text
                            if (percent in 0f..100f) { bar.isIndeterminate = false; bar.value = percent.toInt() }
                            else bar.isIndeterminate = true
                        }
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Nu am putut porni browserul de login", t)
                    SwingUtilities.invokeLater {
                        status.text = "<html><center>Nu am putut porni browserul de login.<br>${t.message ?: ""}</center></html>"
                        bar.isVisible = false
                    }
                    return@thread
                }

                // daca browserul nu apare in 45 de secunde, aratam o alternativa
                thread(name = "jcef-watchdog", isDaemon = true) {
                    Thread.sleep(45_000)
                    if (!finished && browser == null) SwingUtilities.invokeLater {
                        status.text = "<html><center>Browserul de login nu a pornit.<br><br>" +
                            "Alternativă: conectează-te la music.youtube.com în Firefox, închide fereastra asta " +
                            "și apasă „Preia login-ul din Firefox” în Setări.</center></html>"
                        bar.isVisible = false
                    }
                }

                SwingUtilities.invokeLater {
                    if (finished) return@invokeLater
                    val c = app.createClient()
                    client = c
                    var capturing = false

                    c.addLoadHandler(object : CefLoadHandlerAdapter() {
                        override fun onLoadEnd(b: CefBrowser, fr: CefFrame, httpStatusCode: Int) {
                            if (!fr.isMain) return
                            val host = runCatching { URI(b.url).host }.getOrNull().orEmpty()
                            if (host == "music.youtube.com") {
                                // citim visitorData si dataSyncId din pagina, prin titlul documentului
                                b.executeJavaScript(
                                    """
                                    (function(){try{var c=window.ytcfg;var g=function(k){return c&&c.get?c.get(k):null};
                                    document.title='$DATA_PREFIX'+JSON.stringify({v:g('VISITOR_DATA'),d:g('DATASYNC_ID'),l:!!g('LOGGED_IN')});}
                                    catch(e){document.title='$DATA_PREFIX{}';}})();
                                    """.trimIndent(),
                                    b.url, 0,
                                )
                            }
                        }
                    })

                    c.addDisplayHandler(object : CefDisplayHandlerAdapter() {
                        override fun onTitleChange(b: CefBrowser, title: String?) {
                            if (title == null || !title.startsWith(DATA_PREFIX) || capturing) return
                            capturing = true
                            thread(name = "login-capture", isDaemon = true) {
                                val data = runCatching { Json.parseToJsonElement(title.removePrefix(DATA_PREFIX)).jsonObject }.getOrNull()
                                val visitor = data?.get("v")?.jsonPrimitive?.content?.takeIf { it != "null" }
                                val dataSyncId = data?.get("d")?.jsonPrimitive?.content?.takeIf { it != "null" }
                                val cookie = collectCookies()
                                val loggedIn = cookie.contains("SAPISID=") || cookie.contains("__Secure-3PAPISID=")
                                Log.i(TAG, "Pagina YouTube Music incarcata; logat=$loggedIn")
                                if (loggedIn) {
                                    Account.login(cookie, visitor, dataSyncId)
                                    finish(true)
                                } else {
                                    // inca nu s-a conectat (ex. a ajuns pe music.youtube.com fara login): ramanem
                                    capturing = false
                                }
                            }
                        }
                    })

                    val b = c.createBrowser(LOGIN_URL, useOsr, false)
                    browser = b
                    f.contentPane.removeAll()
                    f.contentPane.add(b.uiComponent, BorderLayout.CENTER)
                    f.revalidate()
                    f.repaint()
                }
            }
        }
    }

    /** Toate cookie-urile pentru YouTube (inclusiv cele HttpOnly), unite intr-un singur sir. */
    fun collectCookies(): String {
        val parts = ConcurrentHashMap<String, String>()
        val manager = CefCookieManager.getGlobalManager() ?: return ""
        for (url in listOf("https://www.youtube.com", "https://music.youtube.com")) {
            val latch = CountDownLatch(1)
            val ok = manager.visitUrlCookies(url, true, object : CefCookieVisitor {
                override fun visit(cookie: CefCookie, count: Int, total: Int, delete: BoolRef): Boolean {
                    if (cookie.name.isNotBlank()) parts[cookie.name] = cookie.value
                    if (count >= total - 1) latch.countDown()
                    return true
                }
            })
            if (ok) latch.await(1500, TimeUnit.MILLISECONDS)
        }
        return parts.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}
