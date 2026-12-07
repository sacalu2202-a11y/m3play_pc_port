package com.j.m3play.desktop.ui.components

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.j.m3play.desktop.core.formatDuration
import com.j.m3play.desktop.library.DownloadState
import com.j.m3play.desktop.library.EntryKind
import com.j.m3play.desktop.library.MediaLibrary
import com.j.m3play.desktop.player.Player
import com.j.m3play.desktop.player.Track

/** Coperta: foloseste fisierul local daca exista (merge offline), altfel linkul. */
@Composable
fun Cover(
    trackId: String?,
    url: String?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    placeholder: ImageVector = Icons.Default.MusicNote,
) {
    val entries by MediaLibrary.entries.collectAsState()
    val local = trackId?.let { id -> entries[id]?.coverPath?.let { p -> java.io.File(p) }?.takeIf { f -> f.exists() } }
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (local == null && url == null) {
            Icon(placeholder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            AsyncImage(
                model = local ?: url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

data class MenuAction(val label: String, val onClick: () -> Unit)

/** Actiunile standard pentru o melodie (meniu ⋮ si click dreapta). */
fun trackActions(
    track: Track,
    onOpenAlbum: ((String, String) -> Unit)? = null,
    onOpenArtist: ((String, String) -> Unit)? = null,
    extra: List<MenuAction> = emptyList(),
): List<MenuAction> = buildList {
    add(MenuAction("Redă acum") { Player.playWithRadio(track) })
    add(MenuAction("Redă următoarea") { Player.playNext(track) })
    add(MenuAction("Adaugă în coadă") { Player.addToQueue(listOf(track)) })
    val entry = MediaLibrary.entries.value[track.id]
    if (!track.isLocal && entry?.kind != EntryKind.DOWNLOAD) add(MenuAction("Descarcă") { MediaLibrary.download(listOf(track)) })
    if (onOpenAlbum != null && track.albumId != null && track.album != null) add(MenuAction("Mergi la album") { onOpenAlbum(track.albumId, track.album) })
    val artist = track.artists.firstOrNull { it.id != null }
    if (onOpenArtist != null && artist?.id != null) add(MenuAction("Mergi la artist") { onOpenArtist(artist.id, artist.name) })
    if (com.j.m3play.desktop.account.Account.isLoggedIn && !track.isLocal) {
        val liked = track.id in com.j.m3play.desktop.account.LikedSongs.ids.value
        add(MenuAction(if (liked) "Nu mai aprecia" else "Apreciază") { com.j.m3play.desktop.account.LikedSongs.toggle(track) })
        add(MenuAction("Adaugă în playlist…") { com.j.m3play.desktop.ui.screens.PlaylistPicker.open(track) })
    }
    addAll(extra)
}

@Composable
fun SongRow(
    track: Track,
    onClick: () -> Unit,
    actions: List<MenuAction>,
    modifier: Modifier = Modifier,
    index: Int? = null,
    showCover: Boolean = true,
    dimmed: Boolean = false,
) {
    val current by Player.current.collectAsState()
    val entries by MediaLibrary.entries.collectAsState()
    val downloads by MediaLibrary.downloads.collectAsState()
    val isCurrent = current?.id == track.id
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var menu by remember { mutableStateOf(false) }

    ContextMenuArea(items = { actions.map { ContextMenuItem(it.label, it.onClick) } }) {
        Row(
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(
                    when {
                        isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        hovered -> MaterialTheme.colorScheme.surfaceContainerHigh
                        else -> MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                    },
                )
                .hoverable(interaction)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (index != null) {
                Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                    if (isCurrent) Icon(Icons.Default.GraphicEq, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    else Text("$index", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(8.dp))
            }
            if (showCover) {
                Cover(track.id, track.thumbnail, Modifier.size(48.dp), RoundedCornerShape(6.dp))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium,
                    color = when {
                        isCurrent -> MaterialTheme.colorScheme.primary
                        dimmed -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    listOfNotNull(track.artistText, track.album).joinToString(" • "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (dimmed) 0.5f else 1f),
                )
            }
            val entry = entries[track.id]
            val dl = downloads[track.id]
            when {
                dl?.status == DownloadState.Status.RUNNING || dl?.status == DownloadState.Status.QUEUED ->
                    CircularProgressIndicator(
                        progress = { dl.progress },
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                dl?.status == DownloadState.Status.FAILED && entry == null ->
                    Icon(Icons.Default.Error, "Descărcare eșuată", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                entry?.kind == EntryKind.DOWNLOAD ->
                    Icon(Icons.Default.DownloadDone, "Descărcată", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                entry?.kind == EntryKind.CACHE ->
                    Icon(Icons.Default.CloudDone, "În cache", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            track.durationSec?.let {
                Text(formatDuration(it.toLong()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Opțiuni") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    actions.forEach { a ->
                        DropdownMenuItem(text = { Text(a.label) }, onClick = { menu = false; a.onClick() })
                    }
                }
            }
        }
    }
}

/** Card pentru album / playlist / artist in randurile orizontale. */
@Composable
fun ItemCard(
    title: String,
    subtitle: String?,
    thumbnail: String?,
    onClick: () -> Unit,
    round: Boolean = false,
    width: Dp = 168.dp,
    placeholder: ImageVector = if (round) Icons.Default.Person else Icons.Default.Album,
    actions: List<MenuAction> = emptyList(),
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    ContextMenuArea(items = { actions.map { ContextMenuItem(it.label, it.onClick) } }) {
        Column(
            Modifier
                .width(width)
                .clip(RoundedCornerShape(12.dp))
                .background(if (hovered) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface.copy(alpha = 0f))
                .hoverable(interaction)
                .clickable(onClick = onClick)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Cover(null, thumbnail, Modifier.size(width - 16.dp), if (round) CircleShape else RoundedCornerShape(10.dp), placeholder)
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun CenterMessage(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, action: (@Composable () -> Unit)? = null) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            icon?.let { Icon(it, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            action?.invoke()
        }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
