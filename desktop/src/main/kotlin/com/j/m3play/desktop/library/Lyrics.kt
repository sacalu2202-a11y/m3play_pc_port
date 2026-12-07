package com.j.m3play.desktop.library

import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.Log
import com.j.m3play.desktop.player.Track
import com.j.m3play.kugou.KuGou
import com.j.m3play.lrclib.LrcLib

data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val synced: Boolean, val lines: List<LyricLine>) {
    /** Indexul randului care se canta la [positionMs]. */
    fun indexAt(positionMs: Long): Int {
        if (!synced) return -1
        var idx = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= positionMs) idx = i else break
        }
        return idx
    }
}

object LyricsRepo {
    private const val TAG = "Lyrics"
    private const val NONE = "#NONE#"
    private val memory = HashMap<String, Lyrics?>()

    private fun cacheFile(id: String) = AppPaths.lyricsDir().resolve(id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".lrc")

    /** Cauta versurile: intai in cache (merge offline), apoi LrcLib, apoi KuGou. */
    suspend fun get(track: Track, online: Boolean): Lyrics? {
        synchronized(memory) { if (memory.containsKey(track.id)) return memory[track.id] }
        val file = cacheFile(track.id)
        if (file.exists()) {
            val text = file.readText()
            val parsed = if (text == NONE) null else parse(text)
            synchronized(memory) { memory[track.id] = parsed }
            return parsed
        }
        if (!online) return null

        val artist = track.artists.firstOrNull()?.name.orEmpty()
        val duration = track.durationSec ?: -1
        val raw = LrcLib.getLyrics(track.title, artist, duration, track.album).getOrNull()
            ?: KuGou.getLyrics(track.title, artist, duration).getOrNull()
        runCatching { file.writeText(raw ?: NONE) }
            .onFailure { Log.w(TAG, "Nu am putut salva versurile", it) }
        val parsed = raw?.let(::parse)
        synchronized(memory) { memory[track.id] = parsed }
        return parsed
    }

    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

    fun parse(text: String): Lyrics? {
        val synced = mutableListOf<LyricLine>()
        val plain = mutableListOf<String>()
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd()
            val tags = timeTag.findAll(line).toList()
            if (tags.isEmpty()) {
                // ignoram metadatele LRC de tipul [ar:...]
                if (!Regex("""^\[[a-z]+:.*]$""").matches(line)) plain += line
                return@forEach
            }
            val content = line.substring(tags.last().range.last + 1).trim()
                .replace(Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>"""), "") // taguri pe cuvinte
            tags.forEach { m ->
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val ms = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
                synced += LyricLine(min * 60_000 + sec * 1000 + ms, content)
            }
        }
        return when {
            synced.isNotEmpty() -> Lyrics(true, synced.sortedBy { it.timeMs })
            plain.any { it.isNotBlank() } -> Lyrics(false, plain.map { LyricLine(0, it) })
            else -> null
        }
    }
}
