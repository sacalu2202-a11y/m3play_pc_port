package com.j.m3play.desktop

import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.library.LyricsRepo
import com.j.m3play.desktop.library.MediaLibrary
import com.j.m3play.desktop.library.Tagger
import com.j.m3play.desktop.player.Mpv
import com.j.m3play.desktop.player.toTrack
import com.j.m3play.desktop.ui.extractSeedColor
import com.j.m3play.desktop.youtube.YTPlayerUtils
import com.j.m3play.innertube.YouTube
import com.j.m3play.innertube.models.SongItem
import com.j.m3play.innertube.models.YouTubeLocale
import com.j.m3play.lrclib.LrcLib
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import kotlin.system.exitProcess

/**
 * Test automat rulat in GitHub Actions (nu face parte din aplicatie):
 * verifica pe un calculator real lantul cautare → stream → mpv → descarcare → taguri → versuri.
 */
fun main(): Unit = runBlocking {
    val results = linkedMapOf<String, String>()
    fun ok(step: String, info: String = "") { results[step] = "OK $info"; println("[OK]   $step $info") }
    fun fail(step: String, t: Throwable?) { results[step] = "FAIL ${t?.message}"; println("[FAIL] $step: ${t?.message}"); t?.printStackTrace() }

    YouTube.locale = YouTubeLocale("RO", "ro")
    runCatching { YouTube.visitorData = YouTube.visitorData().getOrThrow() }
        .onSuccess { ok("visitorData") }.onFailure { fail("visitorData", it) }

    runCatching { YouTube.home().getOrThrow() }
        .onSuccess { ok("home", "${it.sections.size} sectiuni") }.onFailure { fail("home", it) }

    val song = runCatching {
        YouTube.search("Daft Punk Get Lucky", YouTube.SearchFilter.FILTER_SONG).getOrThrow().items.filterIsInstance<SongItem>().first()
    }.onSuccess { ok("search", "${it.title} (${it.id})") }.onFailure { fail("search", it) }.getOrNull()

    if (song != null) {
        val track = song.toTrack()

        runCatching { YouTube.searchSummary("Daft Punk").getOrThrow() }
            .onSuccess { ok("searchSummary", "${it.summaries.size} sectiuni") }.onFailure { fail("searchSummary", it) }

        val playback = runCatching { YTPlayerUtils.playerResponseForPlayback(song.id).getOrThrow() }
            .onSuccess { ok("stream", "${it.mimeType} ${it.format.bitrate}bps c=${it.headers.userAgent.take(30)}") }
            .onFailure { fail("stream", it) }.getOrNull()

        if (playback != null) {
            runCatching {
                val mpv = Mpv.create()
                mpv.setProperty("ao", "null")
                mpv.setProperty("user-agent", playback.headers.userAgent)
                mpv.command("loadfile", playback.streamUrl, "replace")
                val deadline = System.currentTimeMillis() + 30_000
                var loaded = false
                while (System.currentTimeMillis() < deadline) {
                    when (val e = mpv.waitEvent(1.0)) {
                        is Mpv.Event.FileLoaded -> { loaded = true; break }
                        is Mpv.Event.EndFile -> error("mpv EndFile ${e.reason} ${mpv.errorString(e.error)}")
                        else -> {}
                    }
                }
                check(loaded) { "mpv nu a incarcat fisierul in 30s" }
                Thread.sleep(2500)
                val pos = mpv.getDouble("time-pos")
                val dur = mpv.getDouble("duration")
                mpv.destroy()
                "pos=$pos dur=$dur"
            }.onSuccess { ok("mpv", it) }.onFailure { fail("mpv", it) }
        }

        runCatching {
            val m4a = YTPlayerUtils.playerResponseForPlayback(song.id, preferM4a = true).getOrThrow()
            val raw = AppPaths.tempDir().resolve("smoke.m4a.part")
            MediaLibrary.fetchToFile(m4a.streamUrl, m4a.headers, raw)
            val fixed = AppPaths.tempDir().resolve("smoke.m4a")
            val defrag = Tagger.defragmentMp4(raw, fixed)
            val target = if (defrag) fixed else raw
            val cover = AppPaths.tempDir().resolve("smoke.jpg")
            YTPlayerUtils.httpClient.newCall(Request.Builder().url(track.thumbnail!!).build()).execute().use { r ->
                cover.writeBytes(r.body.bytes())
            }
            val tagged = Tagger.writeTags(target, track, cover)
            val info = Tagger.read(target)
            val seed = extractSeedColor(cover.readBytes())
            "${m4a.mimeType} raw=${raw.length()} defrag=$defrag tag=$tagged read=${info?.title}/${info?.artist} art=${info?.artwork?.size} ytid=${info?.youtubeId} seed=$seed"
        }.onSuccess { ok("download+tag", it) }.onFailure { fail("download+tag", it) }

        runCatching {
            val raw = LrcLib.getLyrics(track.title, track.artists.first().name, track.durationSec ?: -1, track.album).getOrThrow()
            val parsed = LyricsRepo.parse(raw)!!
            "synced=${parsed.synced} lines=${parsed.lines.size}"
        }.onSuccess { ok("lyrics", it) }.onFailure { fail("lyrics", it) }
    }

    println("\n===== REZUMAT =====")
    results.forEach { (k, v) -> println("$k: $v") }
    exitProcess(if (results.values.any { it.startsWith("FAIL") }) 1 else 0)
}
