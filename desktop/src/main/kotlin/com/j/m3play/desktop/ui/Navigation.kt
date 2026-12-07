package com.j.m3play.desktop.ui

import androidx.compose.runtime.mutableStateListOf
import com.j.m3play.desktop.player.Player
import com.j.m3play.desktop.player.hiResThumbnail
import com.j.m3play.desktop.player.toTrack
import com.j.m3play.desktop.ui.components.MenuAction
import com.j.m3play.desktop.ui.components.trackActions
import com.j.m3play.innertube.models.AlbumItem
import com.j.m3play.innertube.models.ArtistItem
import com.j.m3play.innertube.models.PlaylistItem
import com.j.m3play.innertube.models.SongItem
import com.j.m3play.innertube.models.YTItem

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data object Settings : Screen
    data class Album(val browseId: String, val title: String) : Screen
    data class Playlist(val playlistId: String, val title: String) : Screen
    data class Artist(val browseId: String, val title: String) : Screen
    data object History : Screen
}

class Navigator {
    private val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()
    val root: Screen get() = stack.first()
    val canGoBack: Boolean get() = stack.size > 1

    fun navigate(screen: Screen) {
        if (stack.last() != screen) stack.add(screen)
    }

    fun switchTab(tab: Screen) {
        stack.clear()
        stack.add(tab)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun openAlbum(id: String, title: String) = navigate(Screen.Album(id, title))
    fun openArtist(id: String, title: String) = navigate(Screen.Artist(id, title))

    /** Ce se intampla cand dai click pe un element de la YouTube Music. */
    fun open(item: YTItem) {
        when (item) {
            is SongItem -> Player.playWithRadio(item.toTrack())
            is AlbumItem -> navigate(Screen.Album(item.browseId, item.title))
            is PlaylistItem -> navigate(Screen.Playlist(item.id, item.title))
            is ArtistItem -> navigate(Screen.Artist(item.id, item.title))
        }
    }

    fun actionsFor(item: YTItem): List<MenuAction> = when (item) {
        is SongItem -> trackActions(item.toTrack(), ::openAlbum, ::openArtist)
        else -> emptyList()
    }
}

fun YTItem.subtitle(): String? = when (this) {
    is SongItem -> artists.joinToString(", ") { it.name }
    is AlbumItem -> listOfNotNull("Album", artists?.joinToString(", ") { it.name }, year?.toString()).joinToString(" • ")
    is PlaylistItem -> listOfNotNull("Playlist", author?.name, songCountText).joinToString(" • ")
    is ArtistItem -> "Artist"
}

fun YTItem.cardThumbnail(): String? = thumbnail?.hiResThumbnail(320)
