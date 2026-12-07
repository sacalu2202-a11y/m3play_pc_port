package com.j.m3play.desktop.library

import com.j.m3play.desktop.core.Log
import com.j.m3play.desktop.player.Track
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory
import org.mp4parser.muxer.builder.DefaultMp4Builder
import org.mp4parser.muxer.container.mp4.MovieCreator
import java.io.File
import java.io.FileOutputStream
import java.util.logging.Level
import java.util.logging.Logger

/** Scrie si citeste taguri (titlu, artist, album, coperta) in fisierele audio. */
object Tagger {
    private const val TAG = "Tagger"

    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    /**
     * Fisierele M4A de la YouTube sunt "fragmentate" (DASH). Multe playere si bibliotecile de taguri
     * nu se descurca cu ele, asa ca le rescriem ca MP4 normal (fara re-encodare, calitatea ramane aceeasi).
     */
    fun defragmentMp4(src: File, dst: File): Boolean = try {
        val movie = MovieCreator.build(src.absolutePath)
        try {
            val container = DefaultMp4Builder().build(movie)
            FileOutputStream(dst).use { fos -> container.writeContainer(fos.channel) }
        } finally {
            movie.tracks.forEach { runCatching { it.close() } }
        }
        dst.length() > 0
    } catch (t: Throwable) {
        Log.w(TAG, "Nu am putut rescrie MP4-ul ${src.name}", t)
        dst.delete()
        false
    }

    fun writeTags(file: File, track: Track, cover: File?): Boolean = try {
        val af = AudioFileIO.read(file)
        val tag = af.tagOrCreateAndSetDefault
        tag.setField(FieldKey.TITLE, track.title)
        if (track.artists.isNotEmpty()) {
            tag.setField(FieldKey.ARTIST, track.artistText)
            tag.setField(FieldKey.ALBUM_ARTIST, track.artists.first().name)
        }
        track.album?.let { tag.setField(FieldKey.ALBUM, it) }
        track.year?.let { tag.setField(FieldKey.YEAR, it.toString()) }
        if (!track.isLocal) tag.setField(FieldKey.COMMENT, "ytid:${track.id}")
        if (cover != null && cover.exists() && cover.length() > 0) {
            val art = ArtworkFactory.createArtworkFromFile(cover)
            tag.deleteArtworkField()
            tag.setField(art)
        }
        af.commit()
        true
    } catch (t: Throwable) {
        Log.w(TAG, "Nu am putut scrie tagurile in ${file.name}", t)
        false
    }

    data class FileInfo(
        val title: String?,
        val artist: String?,
        val album: String?,
        val year: Int?,
        val durationSec: Int?,
        val artwork: ByteArray?,
        val youtubeId: String?,
    )

    fun read(file: File): FileInfo? = try {
        val af = AudioFileIO.read(file)
        val tag = af.tag
        val comment = tag?.getFirst(FieldKey.COMMENT).orEmpty()
        FileInfo(
            title = tag?.getFirst(FieldKey.TITLE)?.takeIf { it.isNotBlank() },
            artist = tag?.getFirst(FieldKey.ARTIST)?.takeIf { it.isNotBlank() },
            album = tag?.getFirst(FieldKey.ALBUM)?.takeIf { it.isNotBlank() },
            year = tag?.getFirst(FieldKey.YEAR)?.take(4)?.toIntOrNull(),
            durationSec = af.audioHeader?.trackLength,
            artwork = runCatching { tag?.firstArtwork?.binaryData }.getOrNull(),
            youtubeId = Regex("ytid:([A-Za-z0-9_-]{11})").find(comment)?.groupValues?.get(1),
        )
    } catch (t: Throwable) {
        null
    }
}
