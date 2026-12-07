package com.j.m3play.desktop.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.j.m3play.desktop.account.Account
import com.j.m3play.desktop.account.AccountLibrary
import com.j.m3play.desktop.account.LikedSongs
import com.j.m3play.desktop.account.LoginBrowser
import com.j.m3play.desktop.library.NetworkMonitor
import com.j.m3play.desktop.player.Player
import com.j.m3play.desktop.player.Track
import com.j.m3play.desktop.player.toTrack
import com.j.m3play.desktop.ui.Navigator
import com.j.m3play.desktop.ui.Screen
import com.j.m3play.desktop.ui.cardThumbnail
import com.j.m3play.desktop.ui.components.CenterMessage
import com.j.m3play.desktop.ui.components.Cover
import com.j.m3play.desktop.ui.components.ItemCard
import com.j.m3play.desktop.ui.components.Loading
import com.j.m3play.desktop.ui.components.SectionTitle
import com.j.m3play.desktop.ui.components.SongRow
import com.j.m3play.desktop.ui.components.trackActions
import com.j.m3play.desktop.ui.subtitle
import com.j.m3play.innertube.YouTube
import com.j.m3play.innertube.models.ArtistItem
import com.j.m3play.innertube.models.PlaylistItem
import com.j.m3play.innertube.pages.HistoryPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

// ------------------------------------------------------------------ butonul de login

@Composable
fun LoginButton(modifier: Modifier = Modifier) {
    var opening by remember { mutableStateOf(false) }
    Button(
        onClick = {
            opening = true
            LoginBrowser.open { opening = false }
        },
        enabled = !opening,
        modifier = modifier,
    ) {
        Icon(Icons.Default.AccountCircle, null)
        Spacer(Modifier.size(8.dp))
        Text(if (opening) "Se deschide fereastra de login…" else "Conectează-te la YouTube Music")
    }
}

@Composable
fun FirefoxImportButton(onMessage: (String) -> Unit) {
    val available = remember { com.j.m3play.desktop.account.FirefoxImport.isAvailable() }
    if (!available) return
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    androidx.compose.material3.OutlinedButton(
        onClick = {
            busy = true
            scope.launch {
                val (_, msg) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.j.m3play.desktop.account.FirefoxImport.importAndLogin()
                }
                onMessage(msg)
                busy = false
            }
        },
        enabled = !busy,
    ) { Text(if (busy) "Caut în Firefox…" else "Preia login-ul din Firefox") }
}

/** Sectiunea „Cont” din Setari. */
@Composable
fun AccountSettingsContent() {
    val acc by Account.state.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    if (!acc.loggedIn) {
        Text(
            "Conectează-te ca să vezi playlisturile tale, melodiile apreciate și recomandări personalizate. " +
                "La prima conectare se descarcă o singură dată un mic browser (~100 MB) pentru pagina de login Google. " +
                "Dacă ești deja conectat la YouTube în Firefox, poți prelua direct login-ul de acolo.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            LoginButton()
            FirefoxImportButton { message = it }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Cover(null, acc.avatar, Modifier.size(56.dp), CircleShape, Icons.Default.AccountCircle)
            Column(Modifier.weight(1f)) {
                Text(acc.name ?: "Cont YouTube Music", style = MaterialTheme.typography.titleMedium)
                acc.email?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            TextButton(onClick = { Account.logout() }) { Text("Deconectează-te") }
        }
    }
}

// ------------------------------------------------------------------ butonul ❤

@Composable
fun LikeButton(track: Track, modifier: Modifier = Modifier) {
    val acc by Account.state.collectAsState()
    val liked by LikedSongs.ids.collectAsState()
    if (!acc.loggedIn || track.isLocal) return
    val isLiked = track.id in liked
    IconButton(onClick = { LikedSongs.toggle(track) }, modifier = modifier) {
        Icon(
            if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            if (isLiked) "Nu mai aprecia" else "Apreciază",
            tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ------------------------------------------------------------------ alegerea unui playlist

object PlaylistPicker {
    val pending = MutableStateFlow<Track?>(null)
    fun open(track: Track) { pending.value = track }
}

@Composable
fun PlaylistPickerDialog(onMessage: (String) -> Unit) {
    val track by PlaylistPicker.pending.collectAsState()
    val t = track ?: return
    var playlists by remember(t.id) { mutableStateOf<List<PlaylistItem>?>(null) }
    var newName by remember(t.id) { mutableStateOf("") }
    var busy by remember(t.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(t.id) { playlists = AccountLibrary.editablePlaylists() }

    fun add(playlistId: String, title: String) {
        busy = true
        scope.launch {
            YouTube.addToPlaylist(playlistId.removePrefix("VL"), t.id)
                .onSuccess { onMessage("Adăugată în „$title”") }
                .onFailure { onMessage("Nu am putut adăuga: ${it.message}") }
            busy = false
            PlaylistPicker.pending.value = null
        }
    }

    AlertDialog(
        onDismissRequest = { PlaylistPicker.pending.value = null },
        title = { Text("Adaugă „${t.title}” în playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val list = playlists
                when {
                    list == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    list.isEmpty() -> Text("Nu ai încă playlisturi proprii.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(list, key = { it.id }) { p ->
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = !busy) { add(p.id, p.title) }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Cover(null, p.cardThumbnail(), Modifier.size(40.dp), RoundedCornerShape(6.dp))
                                Text(p.title)
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it },
                        placeholder = { Text("Playlist nou…") }, singleLine = true, modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        enabled = newName.isNotBlank() && !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                YouTube.createPlaylist(newName.trim())
                                    .onSuccess { id ->
                                        AccountLibrary.invalidate()
                                        add(id, newName.trim())
                                    }
                                    .onFailure { onMessage("Nu am putut crea playlistul: ${it.message}"); busy = false }
                            }
                        },
                    ) { Icon(Icons.Default.Add, "Creează") }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { PlaylistPicker.pending.value = null }) { Text("Anulează") } },
    )
}

// ------------------------------------------------------------------ biblioteca din cont

@Composable
fun AccountLibraryView(nav: Navigator) {
    val acc by Account.state.collectAsState()
    val online by NetworkMonitor.online.collectAsState()
    val playlists by AccountLibrary.playlists.collectAsState()
    val albums by AccountLibrary.albums.collectAsState()
    val artists by AccountLibrary.artists.collectAsState()
    val loading by AccountLibrary.loading.collectAsState()
    val error by AccountLibrary.error.collectAsState()
    val scope = rememberCoroutineScope()

    if (!acc.loggedIn) {
        var msg by remember { mutableStateOf<String?>(null) }
        CenterMessage("Conectează-te ca să vezi biblioteca din contul tău YouTube Music.", icon = Icons.Default.AccountCircle) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LoginButton()
                FirefoxImportButton { msg = it }
            }
            msg?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
        return
    }
    if (!online) {
        CenterMessage("Biblioteca din cont are nevoie de internet.", icon = Icons.Default.CloudOff)
        return
    }
    LaunchedEffect(acc.loggedIn) { AccountLibrary.load() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                QuickCard("Melodii apreciate", Icons.Default.Favorite) { nav.navigate(Screen.Playlist("LM", "Melodii apreciate")) }
                QuickCard("Istoric", Icons.Default.History) { nav.navigate(Screen.History) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { scope.launch { AccountLibrary.load(force = true) } }, enabled = !loading) {
                    Icon(Icons.Default.Refresh, "Reîncarcă")
                }
            }
        }
        if (loading && playlists == null) item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        error?.let { e -> item { Text("Eroare: $e", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) } }
        listOf(
            "Playlisturile tale" to playlists,
            "Albume salvate" to albums,
            "Artiști" to artists,
        ).forEach { (title, items) ->
            if (!items.isNullOrEmpty()) {
                item(key = "h_$title") { SectionTitle(title) }
                item(key = "r_$title") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
                        items(items, key = { it.id }) { item ->
                            ItemCard(item.title, item.subtitle(), item.cardThumbnail(), onClick = { nav.open(item) }, round = item is ArtistItem)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickCard(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(title, color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.Medium)
        }
    }
}

// ------------------------------------------------------------------ istoric

@Composable
fun HistoryScreen(nav: Navigator) {
    var page by remember { mutableStateOf<HistoryPage?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val online by NetworkMonitor.online.collectAsState()
    LaunchedEffect(online) {
        if (online && page == null) YouTube.musicHistory().onSuccess { page = it }.onFailure { error = it.message }
    }
    val p = page
    when {
        p != null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 56.dp, bottom = 24.dp)) {
            p.sections.orEmpty().forEach { section ->
                item(key = "h_" + section.title) { SectionTitle(section.title) }
                val tracks = section.songs.map { it.toTrack() }
                itemsIndexed(tracks, key = { i, t -> section.title + i + t.id }) { i, t ->
                    SongRow(t, onClick = { Player.playList(tracks, i) }, actions = trackActions(t, nav::openAlbum, nav::openArtist))
                }
            }
        }
        !online -> CenterMessage("Istoricul are nevoie de internet.", icon = Icons.Default.CloudOff)
        error != null -> CenterMessage("Nu am putut încărca istoricul: $error")
        else -> Loading()
    }
}
