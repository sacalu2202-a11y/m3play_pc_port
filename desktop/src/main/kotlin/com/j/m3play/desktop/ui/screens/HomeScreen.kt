package com.j.m3play.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.j.m3play.desktop.library.NetworkMonitor
import com.j.m3play.desktop.ui.Navigator
import com.j.m3play.desktop.ui.Screen
import com.j.m3play.desktop.ui.cardThumbnail
import com.j.m3play.desktop.ui.components.CenterMessage
import com.j.m3play.desktop.ui.components.ItemCard
import com.j.m3play.desktop.ui.components.Loading
import com.j.m3play.desktop.ui.components.SectionTitle
import com.j.m3play.desktop.ui.subtitle
import com.j.m3play.innertube.YouTube
import com.j.m3play.innertube.models.ArtistItem
import com.j.m3play.innertube.pages.HomePage
import kotlinx.coroutines.flow.MutableStateFlow

/** Pastram pagina incarcata cat timp ruleaza aplicatia. */
private object HomeState {
    val page = MutableStateFlow<HomePage?>(null)
    val error = MutableStateFlow<String?>(null)
    val loading = MutableStateFlow(false)
}

/** Reincarca pagina principala (ex. dupa conectare/deconectare). */
fun resetHome() {
    HomeState.page.value = null
    HomeState.error.value = null
    HomeState.loading.value = false
}

@Composable
fun HomeScreen(nav: Navigator) {
    val online by NetworkMonitor.online.collectAsState()
    val page by HomeState.page.collectAsState()
    val error by HomeState.error.collectAsState()
    val loading by HomeState.loading.collectAsState()

    LaunchedEffect(online) {
        if (online && HomeState.page.value == null && !HomeState.loading.value) {
            HomeState.loading.value = true
            HomeState.error.value = null
            YouTube.home()
                .onSuccess { HomeState.page.value = it }
                .onFailure { HomeState.error.value = it.message ?: "Eroare necunoscută"; NetworkMonitor.reportFailure() }
            HomeState.loading.value = false
        }
    }

    when {
        !online && page == null -> CenterMessage(
            "Ești offline. Poți asculta melodiile descărcate și pe cele din cache.",
            icon = Icons.Default.CloudOff,
        ) { Button(onClick = { nav.switchTab(Screen.Library) }) { Text("Deschide biblioteca") } }
        loading && page == null -> Loading()
        page == null -> CenterMessage("Nu am putut încărca pagina principală: ${error.orEmpty()}") {
            Button(onClick = { HomeState.page.value = null; HomeState.error.value = null; HomeState.loading.value = false }) { Text("Reîncearcă") }
        }
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp)) {
            page!!.sections.forEach { section ->
                item(key = "t_" + section.title) { SectionTitle(section.title) }
                item(key = "r_" + section.title) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(section.items, key = { it.id }) { item ->
                            ItemCard(
                                title = item.title,
                                subtitle = item.subtitle(),
                                thumbnail = item.cardThumbnail(),
                                onClick = { nav.open(item) },
                                round = item is ArtistItem,
                                actions = nav.actionsFor(item),
                            )
                        }
                    }
                }
                item(key = "s_" + section.title) { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}
