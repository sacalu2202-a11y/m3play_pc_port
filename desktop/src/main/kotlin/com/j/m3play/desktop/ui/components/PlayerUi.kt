package com.j.m3play.desktop.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.j.m3play.desktop.core.RepeatMode
import com.j.m3play.desktop.core.formatDuration
import com.j.m3play.desktop.library.DownloadState
import com.j.m3play.desktop.library.EntryKind
import com.j.m3play.desktop.library.LyricsRepo
import com.j.m3play.desktop.library.Lyrics
import com.j.m3play.desktop.library.MediaLibrary
import com.j.m3play.desktop.library.NetworkMonitor
import com.j.m3play.desktop.player.Player
import com.j.m3play.desktop.player.Track

enum class SidePanel { QUEUE, LYRICS }

// ------------------------------------------------------------------ bara de jos

@Composable
fun PlayerBar(
    onExpand: () -> Unit,
    sidePanel: SidePanel?,
    onSidePanel: (SidePanel?) -> Unit,
    onOpenArtist: (String, String) -> Unit,
) {
    val track by Player.current.collectAsState()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().height(88.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // stanga: melodia curenta
            Row(Modifier.weight(0.3f), verticalAlignment = Alignment.CenterVertically) {
                val t = track
                if (t != null) {
                    Cover(t.id, t.thumbnail, Modifier.size(58.dp).clickable(onClick = onExpand), RoundedCornerShape(8.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onExpand))
                        val artist = t.artists.firstOrNull()
                        Text(
                            t.artistText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = if (artist?.id != null) Modifier.clickable { onOpenArtist(artist.id, artist.name) } else Modifier,
                        )
                    }
                    com.j.m3play.desktop.ui.screens.LikeButton(t)
                    DownloadButton(t)
                }
            }
            // centru: comenzi + bara de progres
            Column(Modifier.weight(0.4f), horizontalAlignment = Alignment.CenterHorizontally) {
                Controls(big = false)
                SeekBar(Modifier.widthIn(max = 640.dp))
            }
            // dreapta: versuri, coada, volum
            Row(Modifier.weight(0.3f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                IconToggle(Icons.Default.Lyrics, "Versuri", sidePanel == SidePanel.LYRICS) {
                    onSidePanel(if (sidePanel == SidePanel.LYRICS) null else SidePanel.LYRICS)
                }
                IconToggle(Icons.AutoMirrored.Filled.QueueMusic, "Coadă", sidePanel == SidePanel.QUEUE) {
                    onSidePanel(if (sidePanel == SidePanel.QUEUE) null else SidePanel.QUEUE)
                }
                VolumeControl()
            }
        }
    }
}

@Composable
private fun IconToggle(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, active: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, desc, tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun DownloadButton(t: Track) {
    val entries by MediaLibrary.entries.collectAsState()
    val downloads by MediaLibrary.downloads.collectAsState()
    val online by NetworkMonitor.online.collectAsState()
    if (t.isLocal) return
    val e = entries[t.id]
    val d = downloads[t.id]
    when {
        e?.kind == EntryKind.DOWNLOAD -> IconButton(onClick = {}) { Icon(Icons.Default.DownloadDone, "Descărcată", tint = MaterialTheme.colorScheme.primary) }
        d?.status == DownloadState.Status.RUNNING || d?.status == DownloadState.Status.QUEUED ->
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { d.progress }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        else -> IconButton(onClick = { MediaLibrary.download(listOf(t)) }, enabled = online || e?.kind == EntryKind.CACHE) {
            Icon(Icons.Default.Download, "Descarcă")
        }
    }
}

@Composable
fun Controls(big: Boolean) {
    val playing by Player.isPlaying.collectAsState()
    val loading by Player.isLoading.collectAsState()
    val repeat by Player.repeat.collectAsState()
    val size = if (big) 72.dp else 44.dp
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (big) 16.dp else 6.dp)) {
        IconButton(onClick = { Player.shuffleUpcoming() }) { Icon(Icons.Default.Shuffle, "Amestecă următoarele", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        IconButton(onClick = { Player.previous() }) { Icon(Icons.Default.SkipPrevious, "Anterioara", Modifier.size(if (big) 36.dp else 28.dp)) }
        FilledIconButton(
            onClick = { Player.togglePlayPause() },
            modifier = Modifier.size(size),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
            if (loading) CircularProgressIndicator(Modifier.size(size * 0.45f), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.5.dp)
            else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pauză" else "Redă", Modifier.size(size * 0.55f))
        }
        IconButton(onClick = { Player.next() }) { Icon(Icons.Default.SkipNext, "Următoarea", Modifier.size(if (big) 36.dp else 28.dp)) }
        IconButton(onClick = { Player.cycleRepeat() }) {
            Icon(
                if (repeat == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                "Repetare",
                tint = if (repeat == RepeatMode.OFF) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun SeekBar(modifier: Modifier = Modifier) {
    val pos by Player.position.collectAsState()
    val dur by Player.duration.collectAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: pos.toFloat()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(formatDuration(shown.toLong()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = if (dur > 0) shown.coerceIn(0f, dur.toFloat()) else 0f,
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { Player.seekTo(it.toDouble()) }; dragging = null },
            valueRange = 0f..(if (dur > 0) dur.toFloat() else 1f),
            enabled = dur > 0,
            modifier = Modifier.weight(1f).height(24.dp),
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        )
        Text(formatDuration(dur.toLong()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VolumeControl() {
    val vol by Player.volume.collectAsState()
    var beforeMute by remember { mutableStateOf(80) }
    IconButton(onClick = {
        if (vol > 0) { beforeMute = vol; Player.setVolume(0) } else Player.setVolume(beforeMute.coerceAtLeast(10))
    }) {
        Icon(
            when { vol == 0 -> Icons.AutoMirrored.Filled.VolumeOff; vol < 50 -> Icons.AutoMirrored.Filled.VolumeDown; else -> Icons.AutoMirrored.Filled.VolumeUp },
            "Volum",
        )
    }
    Slider(
        value = vol.toFloat(),
        onValueChange = { Player.setVolume(it.toInt()) },
        valueRange = 0f..100f,
        modifier = Modifier.width(120.dp),
    )
}

// ------------------------------------------------------------------ panou lateral

@Composable
fun SidePanelView(panel: SidePanel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.width(380.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (panel == SidePanel.QUEUE) "Coadă" else "Versuri", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Închide") }
            }
            when (panel) {
                SidePanel.QUEUE -> QueueList()
                SidePanel.LYRICS -> LyricsView(Modifier.fillMaxSize(), compact = true)
            }
        }
    }
}

@Composable
fun QueueList() {
    val queue by Player.queue.collectAsState()
    val index by Player.index.collectAsState()
    val online by NetworkMonitor.online.collectAsState()
    val entries by MediaLibrary.entries.collectAsState()
    val listState = rememberLazyListState()
    LaunchedEffect(index) { if (index > 0) listState.animateScrollToItem((index - 1).coerceAtLeast(0)) }

    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { Player.shuffleUpcoming() }) { Text("Amestecă") }
        TextButton(onClick = { Player.clearUpcoming() }) { Text("Golește următoarele") }
    }
    if (queue.isEmpty()) {
        CenterMessage("Coada e goală.")
        return
    }
    LazyColumn(state = listState, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 16.dp)) {
        itemsIndexed(queue, key = { i, t -> "$i-${t.id}" }) { i, t ->
            val offlineMissing = !online && !(entries[t.id] != null || t.localPath != null)
            SongRow(
                t,
                onClick = { Player.play(i) },
                actions = buildList {
                    add(MenuAction("Redă acum") { Player.play(i) })
                    if (i > 0 && i != index) add(MenuAction("Mută mai sus") { Player.move(i, i - 1) })
                    if (i < queue.lastIndex && i != index) add(MenuAction("Mută mai jos") { Player.move(i, i + 1) })
                    if (i != index) add(MenuAction("Scoate din coadă") { Player.removeAt(i) })
                    if (!t.isLocal) add(MenuAction("Descarcă") { MediaLibrary.download(listOf(t)) })
                },
                dimmed = i < index || offlineMissing,
            )
        }
    }
}

// ------------------------------------------------------------------ versuri

@Composable
fun LyricsView(modifier: Modifier = Modifier, compact: Boolean) {
    val track by Player.current.collectAsState()
    val online by NetworkMonitor.online.collectAsState()
    val pos by Player.position.collectAsState()
    var lyrics by remember { mutableStateOf<Lyrics?>(null) }
    var loadedFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(track?.id, online) {
        val t = track ?: return@LaunchedEffect
        if (loadedFor != t.id) lyrics = null
        val l = LyricsRepo.get(t, online)
        lyrics = l
        loadedFor = t.id
    }
    val listState = rememberLazyListState()
    val ly = lyrics
    val current = ly?.indexAt((pos * 1000).toLong() + 300) ?: -1

    LaunchedEffect(current) {
        if (current >= 0) listState.animateScrollToItem((current - 2).coerceAtLeast(0))
    }

    Box(modifier) {
        when {
            track == null -> CenterMessage("Nu rulează nimic.")
            loadedFor != track?.id -> Loading()
            ly == null -> CenterMessage(if (online) "Nu am găsit versuri pentru această melodie." else "Versurile nu sunt salvate (ești offline).")
            else -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = if (compact) 20.dp else 8.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
            ) {
                itemsIndexed(ly.lines) { i, line ->
                    val active = ly.synced && i == current
                    val alpha by animateFloatAsState(if (!ly.synced || active) 1f else if (i < current) 0.35f else 0.55f)
                    Text(
                        line.text.ifBlank { "♪" },
                        fontSize = if (compact) 18.sp else 28.sp,
                        lineHeight = if (compact) 24.sp else 36.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                        color = (if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface).copy(alpha = alpha),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .then(if (ly.synced) Modifier.clickable { Player.seekTo(line.timeMs / 1000.0) } else Modifier)
                            .padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ ecranul mare "Acum rulează"

@Composable
fun NowPlaying(onClose: () -> Unit, onOpenArtist: (String, String) -> Unit, onOpenAlbum: (String, String) -> Unit) {
    val track by Player.current.collectAsState()
    val error by Player.error.collectAsState()
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize()
            .background(scheme.background)
            .background(Brush.verticalGradient(listOf(scheme.primaryContainer.copy(alpha = 0.85f), scheme.background, scheme.background))),
    ) {
        IconButton(onClick = onClose, modifier = Modifier.padding(16.dp).align(Alignment.TopStart)) {
            Icon(Icons.Default.KeyboardArrowDown, "Închide", Modifier.size(32.dp))
        }
        val t = track
        if (t == null) {
            CenterMessage("Nu rulează nimic.")
            return@Box
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 64.dp, bottom = 32.dp)) {
            val wide = maxWidth > 900.dp
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Cover(
                        t.id, t.thumbnail,
                        Modifier.widthIn(max = 460.dp).fillMaxWidth(0.85f).aspectRatio(1f),
                        RoundedCornerShape(20.dp),
                    )
                    Spacer(Modifier.height(28.dp))
                    Text(t.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    val artist = t.artists.firstOrNull()
                    Text(
                        t.artistText, style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant,
                        modifier = if (artist?.id != null) Modifier.clip(CircleShape).clickable { onClose(); onOpenArtist(artist.id, artist.name) } else Modifier,
                    )
                    if (t.album != null) {
                        Text(
                            t.album, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = if (t.albumId != null) Modifier.clickable { onClose(); onOpenAlbum(t.albumId, t.album) } else Modifier,
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    SeekBar(Modifier.widthIn(max = 560.dp))
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        com.j.m3play.desktop.ui.screens.LikeButton(t)
                        Controls(big = true)
                        DownloadButton(t)
                    }
                    error?.let { Text(it, color = scheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
                }
                if (wide) {
                    Surface(
                        Modifier.weight(1f).fillMaxHeight(),
                        shape = RoundedCornerShape(24.dp),
                        color = scheme.surfaceContainerLow.copy(alpha = 0.6f),
                    ) {
                        LyricsView(Modifier.fillMaxSize().padding(16.dp), compact = false)
                    }
                }
            }
        }
    }
}

val TransparentColor = Color(0x00000000)
