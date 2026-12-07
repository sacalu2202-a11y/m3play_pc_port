package com.j.m3play.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.j.m3play.desktop.core.SettingsStore
import com.j.m3play.desktop.library.MediaLibrary
import com.j.m3play.desktop.library.NetworkMonitor
import com.j.m3play.desktop.player.Player
import com.j.m3play.desktop.ui.components.NowPlaying
import com.j.m3play.desktop.ui.components.PlayerBar
import com.j.m3play.desktop.ui.components.SidePanel
import com.j.m3play.desktop.ui.components.SidePanelView
import com.j.m3play.desktop.ui.screens.AlbumScreen
import com.j.m3play.desktop.ui.screens.ArtistScreen
import com.j.m3play.desktop.ui.screens.HomeScreen
import com.j.m3play.desktop.ui.screens.LibraryScreen
import com.j.m3play.desktop.ui.screens.PlaylistScreen
import com.j.m3play.desktop.ui.screens.SearchScreen
import com.j.m3play.desktop.ui.screens.SettingsScreen
import com.j.m3play.desktop.youtube.YTPlayerUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** Starea UI-ului care trebuie stiuta global (ex. pentru scurtaturi de tastatura). */
object UiFocus {
    @Volatile var textFieldFocused: Boolean = false
}

class AppUiState {
    var expanded by mutableStateOf(false)
    var sidePanel by mutableStateOf<SidePanel?>(null)
}

@Composable
fun M3Theme(content: @Composable () -> Unit) {
    val settings by SettingsStore.state.collectAsState()
    val track by Player.current.collectAsState()
    var seed by remember { mutableStateOf(DefaultSeed) }

    LaunchedEffect(track?.id, settings.dynamicColors) {
        val t = track
        if (!settings.dynamicColors || t == null) { seed = DefaultSeed; return@LaunchedEffect }
        val bytes = withContext(Dispatchers.IO) {
            MediaLibrary.coverFor(t.id)?.readBytes()
                ?: t.thumbnail?.let { url ->
                    runCatching {
                        YTPlayerUtils.httpClient.newCall(Request.Builder().url(url.replace(Regex("=w\\d+-h\\d+"), "=w120-h120")).build())
                            .execute().use { if (it.isSuccessful) it.body.bytes() else null }
                    }.getOrNull()
                }
        }
        seed = bytes?.let { withContext(Dispatchers.Default) { extractSeedColor(it) } } ?: DefaultSeed
    }

    val animatedSeed by animateColorAsState(seed, tween(700))
    val scheme = remember(animatedSeed, settings.pureBlack) { schemeFromSeed(animatedSeed, settings.pureBlack) }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun App(nav: Navigator, ui: AppUiState) {
    val online by NetworkMonitor.online.collectAsState()
    val engineError by Player.engineError.collectAsState()
    val playerError by Player.error.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(playerError) { playerError?.let { snackbar.showSnackbar(it) } }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f)) {
                    SideRail(nav, online)
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        val screen = nav.current
                        Crossfade(screen, animationSpec = tween(180)) { s ->
                            Box(Modifier.fillMaxSize()) {
                                when (s) {
                                    Screen.Home -> HomeScreen(nav)
                                    Screen.Search -> SearchScreen(nav)
                                    Screen.Library -> LibraryScreen(nav)
                                    Screen.Settings -> SettingsScreen()
                                    is Screen.Album -> AlbumScreen(s.browseId, s.title, nav)
                                    is Screen.Playlist -> PlaylistScreen(s.playlistId, s.title, nav)
                                    is Screen.Artist -> ArtistScreen(s.browseId, s.title, nav)
                                    Screen.History -> com.j.m3play.desktop.ui.screens.HistoryScreen(nav)
                                }
                            }
                        }
                        if (nav.canGoBack) {
                            IconButton(
                                onClick = { nav.back() },
                                modifier = Modifier.padding(8.dp).align(Alignment.TopStart)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f), MaterialTheme.shapes.extraLarge),
                            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Înapoi") }
                        }
                        com.j.m3play.desktop.ui.components.UpdateBanner(
                            Modifier.align(Alignment.TopCenter).padding(top = 12.dp, start = 64.dp, end = 16.dp),
                        )
                        if (engineError != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Text(
                                    "Motorul audio nu a pornit: $engineError",
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                    ui.sidePanel?.let { panel -> SidePanelView(panel, onClose = { ui.sidePanel = null }) }
                }
                PlayerBar(
                    onExpand = { ui.expanded = true },
                    sidePanel = ui.sidePanel,
                    onSidePanel = { ui.sidePanel = it },
                    onOpenArtist = nav::openArtist,
                )
            }

            AnimatedVisibility(
                visible = ui.expanded,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                NowPlaying(onClose = { ui.expanded = false }, onOpenArtist = nav::openArtist, onOpenAlbum = nav::openAlbum)
            }

            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 100.dp))

            var pickerMessage by remember { mutableStateOf<String?>(null) }
            com.j.m3play.desktop.ui.screens.PlaylistPickerDialog { pickerMessage = it }
            LaunchedEffect(pickerMessage) { pickerMessage?.let { snackbar.showSnackbar(it); pickerMessage = null } }
        }
    }
}

@Composable
private fun SideRail(nav: Navigator, online: Boolean) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Spacer(Modifier.size(12.dp))
        Text("M3", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.size(20.dp))
        val root = nav.root
        RailItem("Acasă", Icons.Filled.Home, Icons.Outlined.Home, root == Screen.Home) { nav.switchTab(Screen.Home) }
        RailItem("Caută", Icons.Filled.Search, Icons.Filled.Search, root == Screen.Search) { nav.switchTab(Screen.Search) }
        RailItem("Bibliotecă", Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic, root == Screen.Library) { nav.switchTab(Screen.Library) }
        Spacer(Modifier.weight(1f))
        if (!online) {
            Icon(Icons.Default.CloudOff, "Offline", tint = MaterialTheme.colorScheme.error)
            Text("Offline", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.size(12.dp))
        }
        RailItem("Setări", Icons.Filled.Settings, Icons.Outlined.Settings, root == Screen.Settings) { nav.switchTab(Screen.Settings) }
        Spacer(Modifier.size(12.dp))
    }
}

@Composable
private fun RailItem(
    label: String,
    selectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    NavigationRailItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(if (selected) selectedIcon else icon, label) },
        label = { Text(label) },
    )
}

@Suppress("unused")
private val unusedColor = Color.Unspecified
