package com.j.m3play.desktop.player

import com.j.m3play.innertube.models.SongItem
import kotlinx.serialization.Serializable

@Serializable
data class TrackArtist(val name: String, val id: String? = null)

/** O melodie, independenta de sursa (YouTube sau fisier local). */
@Serializable
data class Track(
    val id: String,
    val title: String,
    val artists: List<TrackArtist> = emptyList(),
    val album: String? = null,
    val albumId: String? = null,
    val durationSec: Int? = null,
    val thumbnail: String? = null,
    val year: Int? = null,
    /** Pentru fisiere locale (id incepe cu "local:"). */
    val localPath: String? = null,
) {
    val artistText: String get() = artists.joinToString(", ") { it.name }.ifBlank { "Artist necunoscut" }
    val isLocal: Boolean get() = id.startsWith("local:")
}

private val sizeRegex = Regex("""=w\d+-h\d+(-[a-z0-9-]+)?""")
private val sizeRegex2 = Regex("""=s\d+(-[a-z0-9-]+)?""")

/** Thumbnail-urile YouTube Music vin mici; cerem o varianta mai mare. */
fun String.hiResThumbnail(size: Int = 544): String = when {
    contains("googleusercontent.com") || contains("ggpht.com") -> when {
        sizeRegex.containsMatchIn(this) -> replace(sizeRegex, "=w$size-h$size-l90-rj")
        sizeRegex2.containsMatchIn(this) -> replace(sizeRegex2, "=s$size")
        else -> this
    }
    else -> this
}

fun SongItem.toTrack(): Track = Track(
    id = id,
    title = title,
    artists = artists.map { TrackArtist(it.name, it.id) },
    album = album?.name,
    albumId = album?.id,
    durationSec = duration,
    thumbnail = thumbnail.hiResThumbnail(),
)
