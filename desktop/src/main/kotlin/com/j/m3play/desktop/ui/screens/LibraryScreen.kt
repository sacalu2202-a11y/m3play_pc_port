package com.j.m3play.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.j.m3play.desktop.core.SettingsStore
import com.j.m3play.desktop.core.formatBytes
import com.j.m3play.desktop.library.DownloadState
import com.j.m3play.desktop.library.EntryKind
import com.j.m3play.desktop.library.MediaLibrary
import com.j.m3play.desktop.player.Player
import com.j.m3play.desktop.ui.Navigator
import com.j.m3play.desktop.ui.UiFocus
import com.j.m3play.desktop.ui.components.CenterMessage
import com.j.m3play.desktop.ui.components.MenuAction
import com.j.m3play.desktop.ui.components.SongRow
import com.j.m3play.desktop.ui.components.trackActions
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.io.File

private enum class LibTab(val label: String) { ACCOUNT("Din cont"), DOWNLOADS("Descărcate"), CACHE("Din cache"), LOCAL("Fișiere locale"), ACTIVE("Descărcări") }

@Composable
fun LibraryScreen(nav: Navigator) {
    val entries by MediaLibrary.entries.collectAsState()
    val downloads by MediaLibrary.downloads.collectAsState()
    val settings by SettingsStore.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val current = LibTab.entries[tab]

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Biblioteca ta", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("Filtrează…") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.size(width = 280.dp, height = 52.dp).onFocusChanged { UiFocus.textFieldFocused = it.isFocused },
            )
        }

        val activeCount = downloads.values.count { it.status == DownloadState.Status.QUEUED || it.status == DownloadState.Status.RUNNING }
        PrimaryTabRow(selectedTabIndex = tab) {
            LibTab.entries.forEachIndexed { i, t ->
                if (t == LibTab.ACCOUNT) {
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t.label) })
                    return@forEachIndexed
                }
                val count = when (t) {
                    LibTab.DOWNLOADS -> entries.values.count { it.kind == EntryKind.DOWNLOAD }
                    LibTab.CACHE -> entries.values.count { it.kind == EntryKind.CACHE }
                    LibTab.LOCAL -> entries.values.count { it.kind == EntryKind.LOCAL }
                    LibTab.ACTIVE -> activeCount
                    LibTab.ACCOUNT -> 0
                }
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text("${t.label} ($count)") })
            }
        }

        if (current == LibTab.ACCOUNT) {
            AccountLibraryView(nav)
            return@Column
        }
        if (current == LibTab.ACTIVE) {
            ActiveDownloads(downloads)
            return@Column
        }

        val kind = when (current) { LibTab.DOWNLOADS -> EntryKind.DOWNLOAD; LibTab.CACHE -> EntryKind.CACHE; else -> EntryKind.LOCAL }
        val list = entries.values
            .filter { it.kind == kind }
            .filter { e -> filter.isBlank() || listOfNotNull(e.track.title, e.track.artistText, e.track.album).any { it.contains(filter, true) } }
            .sortedWith(
                if (kind == EntryKind.CACHE) compareByDescending { it.lastAccess }
                else compareBy({ it.track.artists.firstOrNull()?.name?.lowercase() ?: "" }, { it.track.album?.lowercase() ?: "" }, { it.track.title.lowercase() }),
            )
        val tracks = list.map { it.track }

        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { Player.playList(tracks) }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.size(6.dp)); Text("Redă tot")
            }
            FilledTonalButton(onClick = { Player.playList(tracks, shuffle = true) }, enabled = tracks.isNotEmpty()) {
                Icon(Icons.Default.Shuffle, null); Spacer(Modifier.size(6.dp)); Text("Amestecă")
            }
            Spacer(Modifier.weight(1f))
            when (kind) {
                EntryKind.CACHE -> {
                    val used = list.sumOf { it.size }
                    val limit = if (settings.cacheLimitGb <= 0) "nelimitat" else "${settings.cacheLimitGb} GB"
                    Text(
                        if (settings.cacheEnabled) "${formatBytes(used)} din $limit" else "Cache-ul automat e oprit",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { MediaLibrary.clearCache() }, enabled = list.isNotEmpty()) { Text("Golește cache-ul") }
                }
                else -> {
                    TextButton(onClick = { scope.launch { MediaLibrary.scanDownloadDir() } }) { Text("Rescanează folderul") }
                    TextButton(onClick = { openFolder(File(settings.downloadDir)) }) {
                        Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.size(6.dp)); Text("Deschide folderul")
                    }
                }
            }
        }

        if (list.isEmpty()) {
            CenterMessage(
                when (kind) {
                    EntryKind.DOWNLOAD -> "Nu ai descărcat nimic încă. Folosește „Descarcă” din meniul unei melodii sau „Descarcă tot” la un album."
                    EntryKind.CACHE -> if (settings.cacheEnabled) "Melodiile pe care le asculți apar aici automat și merg și fără internet." else "Cache-ul automat e oprit din Setări."
                    else -> "Fișierele audio puse în folderul de descărcări apar aici."
                },
                icon = Icons.Default.LibraryMusic,
            )
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
                itemsIndexed(list, key = { _, e -> e.track.id }) { i, e ->
                    val extra = buildList {
                        if (kind == EntryKind.CACHE) add(MenuAction("Păstrează (descarcă permanent)") { MediaLibrary.download(listOf(e.track)) })
                        add(MenuAction("Arată fișierul") { openFolder(File(e.path).parentFile) })
                        add(MenuAction(if (kind == EntryKind.CACHE) "Scoate din cache" else "Șterge fișierul") { MediaLibrary.delete(e.track.id) })
                    }
                    SongRow(
                        e.track,
                        onClick = { Player.playList(tracks, i) },
                        actions = trackActions(e.track, nav::openAlbum, nav::openArtist, extra),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveDownloads(downloads: Map<String, DownloadState>) {
    val entries by MediaLibrary.entries.collectAsState()
    val active = downloads.entries.filter { it.value.status != DownloadState.Status.DONE }.toList()
    if (active.isEmpty()) {
        CenterMessage("Nicio descărcare în curs.", icon = Icons.Default.LibraryMusic)
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(active, key = { _, it -> it.key }) { _, (id, st) ->
            val title = st.title.ifEmpty { entries[id]?.track?.title ?: id }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row {
                    Text(title, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(
                        when (st.status) {
                            DownloadState.Status.QUEUED -> "În așteptare"
                            DownloadState.Status.RUNNING -> "${(st.progress * 100).toInt()}%"
                            DownloadState.Status.FAILED -> "Eșuat: ${st.error.orEmpty()}"
                            DownloadState.Status.DONE -> "Gata"
                        },
                        color = if (st.status == DownloadState.Status.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

fun openFolder(dir: File?) {
    if (dir == null) return
    runCatching {
        dir.mkdirs()
        Desktop.getDesktop().open(dir)
    }
}
