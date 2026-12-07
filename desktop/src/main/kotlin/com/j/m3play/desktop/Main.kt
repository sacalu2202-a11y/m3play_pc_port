package com.j.m3play.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.crossfade
import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.AppScope
import com.j.m3play.desktop.core.Log
import com.j.m3play.desktop.core.SettingsStore
import com.j.m3play.desktop.library.MediaLibrary
import com.j.m3play.desktop.library.NetworkMonitor
import com.j.m3play.desktop.player.MediaKeys
import com.j.m3play.desktop.player.Player
import com.j.m3play.desktop.ui.App
import com.j.m3play.desktop.ui.AppUiState
import com.j.m3play.desktop.ui.M3Theme
import com.j.m3play.desktop.ui.Navigator
import com.j.m3play.desktop.ui.UiFocus
import com.j.m3play.innertube.YouTube
import com.j.m3play.innertube.models.YouTubeLocale
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath
import java.util.Locale

private fun initBackend() {
    Log.init(AppPaths.logFile)
    Log.i("Main", "Pornesc M3Play Desktop ${com.j.m3play.desktop.core.APP_VERSION} pe ${System.getProperty("os.name")} / Java ${System.getProperty("java.version")}")
    Thread.setDefaultUncaughtExceptionHandler { t, e -> Log.e("Crash", "Eroare neprinsa pe firul ${t.name}", e) }

    val loc = Locale.getDefault()
    YouTube.locale = YouTubeLocale(
        gl = loc.country.takeIf { it.length == 2 } ?: "US",
        hl = loc.language.takeIf { it.isNotBlank() } ?: "en",
    )

    com.j.m3play.desktop.account.Account.init()
    com.j.m3play.desktop.account.Account.onAccountChanged = { com.j.m3play.desktop.ui.screens.resetHome() }
    NetworkMonitor.start()
    MediaLibrary.init()
    Player.init()
    if (SettingsStore.current.mediaKeys) MediaKeys.start()
    com.j.m3play.desktop.core.Updater.checkOnStartup()

    AppScope.launch {
        if (com.j.m3play.desktop.account.Account.visitorData != null) return@launch
        val saved = SettingsStore.current.visitorData
        YouTube.visitorData = saved ?: YouTube.visitorData()
            .onFailure { Log.w("Main", "Nu am putut obtine visitorData", it) }
            .getOrNull()
            ?.also { v -> SettingsStore.update { it.copy(visitorData = v) } }
    }
}

fun main() {
    initBackend()

    application {
        setSingletonImageLoaderFactory { context ->
            ImageLoader.Builder(context)
                .diskCache {
                    DiskCache.Builder()
                        .directory(AppPaths.imageCacheDir().toOkioPath())
                        .maxSizeBytes(300L * 1024 * 1024)
                        .build()
                }
                .memoryCache { MemoryCache.Builder().maxSizeBytes(96L * 1024 * 1024).build() }
                .crossfade(true)
                .build()
        }

        val nav = remember {
            Navigator().apply {
                // folosit doar pentru capturile de ecran automate din CI
                when (System.getenv("M3PLAY_START")) {
                    "search" -> switchTab(com.j.m3play.desktop.ui.Screen.Search)
                    "library" -> switchTab(com.j.m3play.desktop.ui.Screen.Library)
                    "settings" -> switchTab(com.j.m3play.desktop.ui.Screen.Settings)
                    "album" -> navigate(com.j.m3play.desktop.ui.Screen.Album("MPREb_UKzWVDTnPDd", "Random Access Memories"))
                }
            }
        }
        val ui = remember { AppUiState().apply { if (System.getenv("M3PLAY_START") == "nowplaying") expanded = true } }
        val track by Player.current.collectAsState()
        val windowState = rememberWindowState(size = DpSize(1280.dp, 820.dp))

        val exit = {
            Player.shutdown()
            com.j.m3play.desktop.account.LoginBrowser.dispose()
            exitApplication()
        }
        LaunchedEffect(Unit) { com.j.m3play.desktop.core.Updater.onExitRequested = { javax.swing.SwingUtilities.invokeLater { exit() } } }

        Window(
            onCloseRequest = exit,
            state = windowState,
            title = track?.let { "${it.title} — ${it.artistText} · M3Play" } ?: "M3Play",
            onPreviewKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) return@Window false
                when {
                    e.key == Key.Spacebar && !UiFocus.textFieldFocused -> { Player.togglePlayPause(); true }
                    e.key == Key.MediaPlayPause -> { Player.togglePlayPause(); true }
                    e.isCtrlPressed && e.key == Key.DirectionRight -> { Player.next(); true }
                    e.isCtrlPressed && e.key == Key.DirectionLeft -> { Player.previous(); true }
                    e.isCtrlPressed && e.key == Key.DirectionUp -> { Player.setVolume(Player.volume.value + 5); true }
                    e.isCtrlPressed && e.key == Key.DirectionDown -> { Player.setVolume(Player.volume.value - 5); true }
                    e.isCtrlPressed && e.key == Key.F -> { nav.switchTab(com.j.m3play.desktop.ui.Screen.Search); true }
                    e.key == Key.Escape && ui.expanded -> { ui.expanded = false; true }
                    e.key == Key.Escape && nav.canGoBack && !UiFocus.textFieldFocused -> { nav.back(); true }
                    else -> false
                }
            },
        ) {
            LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(980, 640) }
            M3Theme {
                App(nav, ui)
            }
        }
    }
}
