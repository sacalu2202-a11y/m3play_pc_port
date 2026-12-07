package com.j.m3play.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.j.m3play.desktop.library.NetworkMonitor
import com.j.m3play.desktop.player.toTrack
import com.j.m3play.desktop.ui.Navigator
import com.j.m3play.desktop.ui.UiFocus
import com.j.m3play.desktop.ui.cardThumbnail
import com.j.m3play.desktop.ui.components.CenterMessage
import com.j.m3play.desktop.ui.components.ItemCard
import com.j.m3play.desktop.ui.components.Loading
import com.j.m3play.desktop.ui.components.SectionTitle
import com.j.m3play.desktop.ui.components.SongRow
import com.j.m3play.desktop.ui.components.trackActions
import com.j.m3play.desktop.ui.subtitle
import com.j.m3play.innertube.YouTube
import com.j.m3play.innertube.models.AlbumItem
import com.j.m3play.innertube.models.ArtistItem
import com.j.m3play.innertube.models.PlaylistItem
import com.j.m3play.innertube.models.SongItem
import com.j.m3play.innertube.models.YTItem
import com.j.m3play.innertube.pages.SearchSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private enum class Filter(val label: String, val value: YouTube.SearchFilter?) {
    ALL("Toate", null),
    SONGS("Melodii", YouTube.SearchFilter.FILTER_SONG),
    ALBUMS("Albume", YouTube.SearchFilter.FILTER_ALBUM),
    ARTISTS("Artiști", YouTube.SearchFilter.FILTER_ARTIST),
    PLAYLISTS("Playlisturi", YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST),
    VIDEOS("Videoclipuri", YouTube.SearchFilter.FILTER_VIDEO),
}

/** Starea cautarii ramane cand navighezi si te intorci. */
private object SearchState {
    val query = MutableStateFlow("")
    val submitted = MutableStateFlow("")
    val filter = MutableStateFlow(Filter.ALL)
    val summary = MutableStateFlow<List<SearchSummary>?>(null)
    val items = MutableStateFlow<List<YTItem>?>(null)
    val continuation = MutableStateFlow<String?>(null)
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
}

@Composable
fun SearchScreen(nav: Navigator) {
    val scope = rememberCoroutineScope()
    val online by NetworkMonitor.online.collectAsState()
    val query by SearchState.query.collectAsState()
    val submitted by SearchState.submitted.collectAsState()
    val filter by SearchState.filter.collectAsState()
    val summary by SearchState.summary.collectAsState()
    val items by SearchState.items.collectAsState()
    val continuation by SearchState.continuation.collectAsState()
    val loading by SearchState.loading.collectAsState()
    val error by SearchState.error.collectAsState()

    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var focused by remember { mutableStateOf(false) }
    var showSuggestions by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(-1) }
    val focusRequester = remember { FocusRequester() }

    fun runSearch(q: String, f: Filter) {
        if (q.isBlank()) return
        SearchState.query.value = q
        SearchState.submitted.value = q
        SearchState.filter.value = f
        showSuggestions = false
        selected = -1
        scope.launch {
            SearchState.loading.value = true
            SearchState.error.value = null
            SearchState.summary.value = null
            SearchState.items.value = null
            SearchState.continuation.value = null
            if (f.value == null) {
                YouTube.searchSummary(q)
                    .onSuccess { SearchState.summary.value = it.summaries }
                    .onFailure { SearchState.error.value = it.message; NetworkMonitor.reportFailure() }
            } else {
                YouTube.search(q, f.value)
                    .onSuccess { SearchState.items.value = it.items; SearchState.continuation.value = it.continuation }
                    .onFailure { SearchState.error.value = it.message; NetworkMonitor.reportFailure() }
            }
            SearchState.loading.value = false
        }
    }

    LaunchedEffect(Unit) { if (SearchState.submitted.value.isEmpty()) focusRequester.requestFocus() }

    // Cand campul pierde focusul (ex. click pe o sugestie), ascundem lista abia dupa ce s-a procesat click-ul.
    LaunchedEffect(focused) {
        if (!focused) { delay(250); showSuggestions = false; selected = -1 }
    }

    LaunchedEffect(query) {
        selected = -1
        if (query.isBlank() || !online || !showSuggestions) { suggestions = emptyList(); return@LaunchedEffect }
        delay(250)
        YouTube.searchSuggestions(query).onSuccess { suggestions = it.queries.take(8) }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(16.dp)) {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { SearchState.query.value = it; showSuggestions = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { focused = it.isFocused; UiFocus.textFieldFocused = it.isFocused }
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val visible = showSuggestions && suggestions.isNotEmpty()
                            when {
                                e.key == Key.Escape && visible -> { showSuggestions = false; true }
                                e.key == Key.DirectionDown && visible -> { selected = (selected + 1).coerceAtMost(suggestions.lastIndex); true }
                                e.key == Key.DirectionUp && visible -> { selected = (selected - 1).coerceAtLeast(-1); true }
                                (e.key == Key.Enter || e.key == Key.NumPadEnter) && visible && selected in suggestions.indices -> {
                                    runSearch(suggestions[selected], filter); true
                                }
                                else -> false
                            }
                        },
                    placeholder = { Text("Caută melodii, albume, artiști…") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { SearchState.query.value = ""; focusRequester.requestFocus() }) {
                            Icon(Icons.Default.Clear, "Șterge")
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch(query, filter) }),
                )
                if (submitted.isNotEmpty()) {
                    LazyRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(Filter.entries) { f ->
                            FilterChip(selected = f == filter, onClick = { runSearch(submitted, f) }, label = { Text(f.label) })
                        }
                    }
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            when {
                !online -> CenterMessage("Căutarea are nevoie de internet.", icon = Icons.Default.CloudOff)
                loading -> Loading()
                error != null -> CenterMessage("Căutarea a eșuat: $error") {
                    TextButton(onClick = { runSearch(submitted, filter) }) { Text("Reîncearcă") }
                }
                summary != null -> SummaryResults(summary!!, nav)
                items != null -> ListResults(items!!, continuation, nav) {
                    val c = SearchState.continuation.value ?: return@ListResults
                    scope.launch {
                        YouTube.searchContinuation(c).onSuccess {
                            SearchState.items.value = (SearchState.items.value.orEmpty() + it.items).distinctBy { i -> i.id }
                            SearchState.continuation.value = it.continuation
                        }
                    }
                }
                else -> CenterMessage("Scrie ceva și apasă Enter.", icon = Icons.Default.Search)
            }

            if (showSuggestions && suggestions.isNotEmpty() && query.isNotBlank()) {
                Surface(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        suggestions.forEachIndexed { i, s ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(if (i == selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .clickable { runSearch(s, filter) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(s)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryResults(summary: List<SearchSummary>, nav: Navigator) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        summary.forEach { s ->
            item(key = "h_" + s.title) { SectionTitle(s.title) }
            val songs = s.items.filterIsInstance<SongItem>()
            val others = s.items.filter { it !is SongItem }
            items(songs, key = { s.title + it.id }) { song ->
                val t = song.toTrack()
                SongRow(t, onClick = { nav.open(song) }, actions = trackActions(t, nav::openAlbum, nav::openArtist), modifier = Modifier.padding(horizontal = 8.dp))
            }
            if (others.isNotEmpty()) item(key = "r_" + s.title) {
                LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
                    items(others, key = { it.id }) { item ->
                        ItemCard(item.title, item.subtitle(), item.cardThumbnail(), onClick = { nav.open(item) }, round = item is ArtistItem)
                    }
                }
            }
        }
    }
}

@Composable
private fun ListResults(items: List<YTItem>, continuation: String?, nav: Navigator, loadMore: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        items(items, key = { it.id }) { item ->
            when (item) {
                is SongItem -> {
                    val t = item.toTrack()
                    SongRow(t, onClick = { nav.open(item) }, actions = trackActions(t, nav::openAlbum, nav::openArtist))
                }
                is AlbumItem, is PlaylistItem, is ArtistItem -> ItemListRow(item) { nav.open(item) }
            }
        }
        if (continuation != null) item {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                LaunchedEffect(items.size) { loadMore() }
                TextButton(onClick = loadMore) { Text("Mai multe rezultate") }
            }
        }
    }
}

@Composable
fun ItemListRow(item: YTItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        com.j.m3play.desktop.ui.components.Cover(
            null, item.cardThumbnail(), Modifier.size(56.dp),
            if (item is ArtistItem) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(8.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(item.title, maxLines = 1, style = MaterialTheme.typography.bodyLarge)
            item.subtitle()?.let { Text(it, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
