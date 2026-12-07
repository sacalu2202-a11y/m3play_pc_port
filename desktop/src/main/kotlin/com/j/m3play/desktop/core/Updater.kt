package com.j.m3play.desktop.core

import com.j.m3play.desktop.youtube.YTPlayerUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import java.awt.Desktop
import java.io.File
import java.net.URI

/** Versiunea aplicatiei, primita din build.gradle.kts (-Dm3play.version). */
val APP_VERSION: String = System.getProperty("m3play.version") ?: "0.0.0-dev"

data class ReleaseInfo(
    val version: String,
    val notes: String,
    val pageUrl: String,
    val assetName: String?,
    val assetUrl: String?,
    val assetSize: Long,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val progress: Float) : UpdateState
    data class Ready(val release: ReleaseInfo, val file: File) : UpdateState
    data class Installing(val release: ReleaseInfo) : UpdateState
    /** Pe Linux, cand instalarea automata nu a mers: aratam comanda. */
    data class ManualInstall(val release: ReleaseInfo, val command: String) : UpdateState
    data class Error(val message: String) : UpdateState
}

/** Verifica pe GitHub Releases daca exista o versiune noua si o instaleaza. */
object Updater {
    private const val TAG = "Updater"
    const val REPO = "sacalu2202-a11y/m3play_pc_port"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Banner-ul poate fi ascuns pentru sesiunea curenta. */
    val dismissed = MutableStateFlow(false)

    fun checkOnStartup() {
        val s = SettingsStore.current
        if (!s.autoCheckUpdates) return
        if (System.currentTimeMillis() - s.lastUpdateCheck < CHECK_INTERVAL_MS && s.cachedLatestVersion == null) return
        AppScope.launch { check(manual = false) }
    }

    suspend fun check(manual: Boolean) {
        if (_state.value is UpdateState.Downloading || _state.value is UpdateState.Installing) return
        _state.value = UpdateState.Checking
        val result = runCatching { fetchLatest() }
        SettingsStore.update { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
        result.onSuccess { latest ->
            val skipped = SettingsStore.current.skippedVersion
            _state.value = when {
                latest == null || !isNewer(latest.version, APP_VERSION) -> UpdateState.UpToDate
                !manual && skipped == latest.version -> UpdateState.UpToDate
                else -> UpdateState.Available(latest)
            }
            SettingsStore.update { it.copy(cachedLatestVersion = (_state.value as? UpdateState.Available)?.release?.version) }
            Log.i(TAG, "Versiunea curenta $APP_VERSION, ultima ${latest?.version}")
        }.onFailure {
            Log.w(TAG, "Verificarea actualizarilor a esuat", it)
            _state.value = if (manual) UpdateState.Error(it.message ?: "Eroare de retea") else UpdateState.Idle
        }
    }

    private suspend fun fetchLatest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases?per_page=10")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "M3PlayDesktop/$APP_VERSION")
            .build()
        val body = YTPlayerUtils.httpClient.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("GitHub a răspuns cu ${r.code}")
            r.body.string()
        }
        val releases = json.parseToJsonElement(body) as JsonArray
        val candidates = releases.map { it.jsonObject }
            .filter { it["draft"]?.jsonPrimitive?.booleanOrNull != true }
            .mapNotNull { toRelease(it) }
        candidates.maxWithOrNull { a, b -> compareVersions(a.version, b.version) }
    }

    private fun toRelease(o: JsonObject): ReleaseInfo? {
        val tag = o["tag_name"]?.jsonPrimitive?.content ?: return null
        val wanted = when (AppPaths.os) {
            OsType.WINDOWS -> ".msi"
            OsType.LINUX -> ".deb"
            OsType.MAC -> ".dmg"
        }
        val asset = o["assets"]?.jsonArray?.map { it.jsonObject }
            ?.firstOrNull { it["name"]?.jsonPrimitive?.content?.endsWith(wanted, true) == true }
        return ReleaseInfo(
            version = tag.removePrefix("v"),
            notes = o["body"]?.jsonPrimitive?.content.orEmpty().trim(),
            pageUrl = o["html_url"]?.jsonPrimitive?.content ?: RELEASES_PAGE,
            assetName = asset?.get("name")?.jsonPrimitive?.content,
            assetUrl = asset?.get("browser_download_url")?.jsonPrimitive?.content,
            assetSize = asset?.get("size")?.jsonPrimitive?.longOrNull ?: 0L,
        )
    }

    private fun parts(v: String): List<Int> =
        v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

    fun compareVersions(a: String, b: String): Int {
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun isNewer(candidate: String, current: String) = compareVersions(candidate, current) > 0

    fun skip(release: ReleaseInfo) {
        SettingsStore.update { it.copy(skippedVersion = release.version, cachedLatestVersion = null) }
        dismissed.value = true
    }

    /** Aplicatia instalata cu MSI (per utilizator) se afla in %LOCALAPPDATA%; varianta portabila nu. */
    private val launcherPath: String? get() = System.getProperty("jpackage.app-path")

    private val isMsiInstall: Boolean
        get() {
            val local = System.getenv("LOCALAPPDATA") ?: return false
            val app = launcherPath ?: return false
            return File(app).absolutePath.startsWith(File(local).absolutePath, ignoreCase = true)
        }

    val canAutoInstall: Boolean
        get() = when (AppPaths.os) {
            OsType.WINDOWS -> isMsiInstall
            OsType.LINUX -> launcherPath?.startsWith("/opt/") == true
            OsType.MAC -> false
        }

    fun openReleasePage(release: ReleaseInfo? = null) {
        runCatching { Desktop.getDesktop().browse(URI(release?.pageUrl ?: RELEASES_PAGE)) }
    }

    /** Descarca pachetul nou, apoi il instaleaza. */
    fun downloadAndInstall(release: ReleaseInfo) {
        val url = release.assetUrl
        if (url == null || !canAutoInstall) {
            openReleasePage(release)
            return
        }
        AppScope.launch {
            try {
                val dir = AppPaths.tempDir().resolve("update").apply { mkdirs() }
                val file = dir.resolve(release.assetName ?: "update")
                _state.value = UpdateState.Downloading(release, 0f)
                YTPlayerUtils.httpClient.newCall(
                    Request.Builder().url(url).header("User-Agent", "M3PlayDesktop/$APP_VERSION").build(),
                ).execute().use { r ->
                    if (!r.isSuccessful) error("Descărcarea a eșuat (${r.code})")
                    val total = r.body.contentLength().takeIf { it > 0 } ?: release.assetSize
                    r.body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(256 * 1024)
                            var done = 0L
                            var lastEmit = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0 && done - lastEmit > 512 * 1024) {
                                    lastEmit = done
                                    _state.value = UpdateState.Downloading(release, (done.toFloat() / total).coerceIn(0f, 1f))
                                }
                            }
                        }
                    }
                }
                _state.value = UpdateState.Ready(release, file)
                install(release, file)
            } catch (t: Throwable) {
                Log.e(TAG, "Actualizarea a esuat", t)
                _state.value = UpdateState.Error(t.message ?: "Actualizarea a eșuat")
            }
        }
    }

    private fun install(release: ReleaseInfo, file: File) {
        _state.value = UpdateState.Installing(release)
        when (AppPaths.os) {
            OsType.WINDOWS -> {
                // Un script mic asteapta inchiderea aplicatiei, ruleaza instalarea si reporneste aplicatia.
                val exe = launcherPath ?: ""
                val script = file.resolveSibling("update.cmd")
                script.writeText(
                    """
                    @echo off
                    timeout /t 2 /nobreak >nul
                    msiexec /i "${file.absolutePath}" /passive /norestart
                    start "" "$exe"
                    """.trimIndent().replace("\n", "\r\n"),
                )
                ProcessBuilder("cmd.exe", "/c", "start", "", "/min", script.absolutePath)
                    .redirectErrorStream(true)
                    .start()
                exitForUpdate()
            }
            OsType.LINUX -> {
                val cmd = "sudo apt install \"${file.absolutePath}\""
                val ok = runCatching {
                    // pkexec afiseaza fereastra grafica pentru parola de administrator
                    ProcessBuilder("pkexec", "apt-get", "install", "-y", file.absolutePath)
                        .inheritIO().start().waitFor() == 0
                }.getOrDefault(false)
                if (ok) {
                    val exe = launcherPath ?: "/opt/m3play/bin/m3play"
                    runCatching { ProcessBuilder("sh", "-c", "sleep 1; \"$exe\" >/dev/null 2>&1 &").start() }
                    exitForUpdate()
                } else {
                    _state.value = UpdateState.ManualInstall(release, cmd)
                }
            }
            OsType.MAC -> openReleasePage(release)
        }
    }

    /** Callback setat de Main ca sa inchida aplicatia curat (salveaza coada, opreste mpv). */
    @Volatile var onExitRequested: () -> Unit = { kotlin.system.exitProcess(0) }

    private fun exitForUpdate() {
        Log.i(TAG, "Inchid aplicatia pentru actualizare")
        onExitRequested()
    }
}
