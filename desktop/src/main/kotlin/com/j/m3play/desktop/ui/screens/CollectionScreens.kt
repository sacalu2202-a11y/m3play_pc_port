package com.j.m3play.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.j.m3play.desktop.library.MediaLibrary
import com.j.m3play.desktop.library.NetworkMonitor
import com.j.m3play.desktop.player.Player
import com.j.m3play.desktop.player.Track
import com.j.m3play.desktop.player.hiResThumbnail
import com.j.m3play.desktop.player.toTrack
import com.j.m3play.desktop.ui.Navigator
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
import com.j.m3play.innertube.models.SongItem
import com.j.m3play.innertube.models.WatchEndpoint
import com.j.m3play.innertube.pages.ArtistSection
import kotlinx.coroutines.launch

private data class Collection(
    val title: String,
    val subtitle: String?,
    val thumbnail: String?,
    val tracks: List<Track>,
    val continuation: String? = null,
)

@Composable
private fun CollectionHeader(c: Collection, label: String) {
    val online by NetworkMonitor.online.collectAsState()
    Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom) {
        Cover(null, c.thumbnail, Modifier.size(200.dp), RoundedCornerShape(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(c.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            c.subtitle?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
            Text("${c.tracks.size} melodii", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Player.playList(c.tracks) }, enabled = c.tracks.isNotEmpty()) {
                    Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.size(6.dp)); Text("Redă")
                }
                FilledTonalButton(onClick = { Player.playList(c.tracks, shuffle = true) }, enabled = c.tracks.isNotEmpty()) {
                    Icon(Icons.Default.Shuffle, null); Spacer(Modifier.size(6.dp)); Text("Amestecă")
                }
                OutlinedButton(onClick = { MediaLibrary.download(c.tracks) }, enabled = c.tracks.isNotEmpty() && online) {
                    Icon(Icons.Default.Download, null); Spacer(Modifier.size(6.dp)); Text("Descarcă tot")
                }
            }
        }
    }
}

@Composable
private fun CollectionBody(c: Collection, label: String, nav: Navigator, showCovers: Boolean, loadMore: (() -> Unit)?) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { CollectionHeader(c, label) }
        itemsIndexed(c.tracks, key = { i, t -> "$i-${t.id}" }) { i, t ->
            SongRow(
                t,
                onClick = { Player.playList(c.tracks, i) },
                actions = trackActions(t, nav::openAlbum, nav::openArtist),
                index = if (showCovers) null else i + 1,
                showCover = showCovers,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        if (loadMore != null && c.continuation != null) item {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                LaunchedEffect(c.tracks.size) { loadMore() }
                TextButton(onClick = loadMore) { Text("Încarcă mai multe") }
            }
        }
    }
}

@Composable
fun AlbumScreen(browseId: String, title: String, nav: Navigator) {
    var data by remember(browseId) { mutableStateOf<Collection?>(null) }
    var error by remember(browseId) { mutableStateOf<String?>(null) }
    val online by NetworkMonitor.online.collectAsState()
    LaunchedEffect(browseId, online) {
        if (data != null || !online) return@LaunchedEffect
        YouTube.album(browseId).onSuccess { page ->
            val thumb = page.album.thumbnail.hiResThumbnail()
            data = Collection(
                title = page.album.title,
                subtitle = listOfNotNull(page.album.artists?.joinToString(", ") { it.name }, page.album.year?.toString()).joinToString(" • "),
                thumbnail = thumb,
                tracks = page.songs.map { s ->
                    s.toTrack().copy(
                        thumbnail = s.thumbnail.takeIf { it.isNotBlank() }?.hiResThumbnail() ?: thumb,
                        album = s.album?.name ?: page.album.title,
                        albumId = s.album?.id ?: page.album.browseId,
                        year = page.album.year,
                    )
                },
            )
        }.onFailure { error = it.message }
    }
    when {
        data != null -> CollectionBody(data!!, "ALBUM", nav, showCovers = false, loadMore = null)
        !online -> CenterMessage("Ești offline.", icon = Icons.Default.CloudOff)
        error != null -> CenterMessage("Nu am putut încărca albumul „$title”: $error")
        else -> Loading()
    }
}

@Composable
fun PlaylistScreen(playlistId: String, title: String, nav: Navigator) {
    var data by remember(playlistId) { mutableStateOf<Collection?>(null) }
    var error by remember(playlistId) { mutableStateOf<String?>(null) }
    val online by NetworkMonitor.online.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(playlistId, online) {
        if (data != null || !online) return@LaunchedEffect
        YouTube.playlist(playlistId).onSuccess { page ->
            data = Collection(
                title = page.playlist.title,
                subtitle = listOfNotNull(page.playlist.author?.name, page.playlist.songCountText).joinToString(" • "),
                thumbnail = page.playlist.thumbnail?.hiResThumbnail(),
                tracks = page.songs.map { it.toTrack() },
                continuation = page.songsContinuation ?: page.continuation,
            )
        }.onFailure { error = it.message }
    }
    var loadingMore by remember { mutableStateOf(false) }
    when {
        data != null -> CollectionBody(data!!, "PLAYLIST", nav, showCovers = true) {
            val d = data ?: return@CollectionBody
            val cont = d.continuation ?: return@CollectionBody
            if (loadingMore) return@CollectionBody
            loadingMore = true
            scope.launch {
                YouTube.playlistContinuation(cont).onSuccess { p ->
                    data = d.copy(tracks = (d.tracks + p.songs.map { it.toTrack() }).distinctBy { it.id }, continuation = p.continuation)
                }.onFailure { data = d.copy(continuation = null) }
                loadingMore = false
            }
        }
        !online -> CenterMessage("Ești offline.", icon = Icons.Default.CloudOff)
        error != null -> CenterMessage("Nu am putut încărca playlistul „$title”: $error")
        else -> Loading()
    }
}

@Composable
fun ArtistScreen(browseId: String, title: String, nav: Navigator) {
    var sections by remember(browseId) { mutableStateOf<List<ArtistSection>?>(null) }
    var artist by remember(browseId) { mutableStateOf<ArtistItem?>(null) }
    var description by remember(browseId) { mutableStateOf<String?>(null) }
    var error by remember(browseId) { mutableStateOf<String?>(null) }
    val online by NetworkMonitor.online.collectAsState()
    LaunchedEffect(browseId, online) {
        if (sections != null || !online) return@LaunchedEffect
        YouTube.artist(browseId).onSuccess { page ->
            artist = page.artist
            sections = page.sections
            description = page.description
        }.onFailure { error = it.message }
    }
    val secs = sections
    when {
        secs != null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(null, artist?.thumbnail?.hiResThumbnail(), Modifier.size(180.dp), CircleShape)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                        Text(artist?.title ?: title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                        description?.let { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                        val radio = artist?.radioEndpoint
                        val shuffle = artist?.shuffleEndpoint
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (shuffle != null) FilledTonalButton(onClick = { playEndpoint(shuffle) }) {
                                Icon(Icons.Default.Shuffle, null); Spacer(Modifier.size(6.dp)); Text("Amestecă")
                            }
                            if (radio != null) OutlinedButton(onClick = { playEndpoint(radio) }) {
                                Icon(Icons.Default.Radio, null); Spacer(Modifier.size(6.dp)); Text("Radio")
                            }
                        }
                    }
                }
            }
            secs.forEach { s ->
                item(key = "h_" + s.title) { SectionTitle(s.title) }
                val songs = s.items.filterIsInstance<SongItem>()
                if (songs.isNotEmpty() && songs.size == s.items.size) {
                    val tracks = songs.map { it.toTrack() }
                    itemsIndexed(tracks, key = { i, t -> s.title + i + t.id }) { i, t ->
                        SongRow(t, onClick = { Player.playList(tracks, i) }, actions = trackActions(t, nav::openAlbum, nav::openArtist), modifier = Modifier.padding(horizontal = 12.dp))
                    }
                } else {
                    item(key = "r_" + s.title) {
                        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                            items(s.items, key = { it.id }) { item ->
                                ItemCard(item.title, item.subtitle(), item.cardThumbnail(), onClick = { nav.open(item) }, round = item is ArtistItem, actions = nav.actionsFor(item))
                            }
                        }
                    }
                }
            }
        }
        !online -> CenterMessage("Ești offline.", icon = Icons.Default.CloudOff)
        error != null -> CenterMessage("Nu am putut încărca artistul „$title”: $error")
        else -> Loading()
    }
}

/** Reda un „endpoint” de la YouTube (radio / shuffle de artist). */
private fun playEndpoint(endpoint: WatchEndpoint) {
    com.j.m3play.desktop.core.AppScope.launch {
        YouTube.next(endpoint).onSuccess { r ->
            val tracks = r.items.map { it.toTrack() }
            if (tracks.isNotEmpty()) Player.playList(tracks)
        }
    }
}
