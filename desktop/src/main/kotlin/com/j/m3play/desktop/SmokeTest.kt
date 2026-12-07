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

    // --- teste care nu depind de YouTube (IP-urile GitHub sunt blocate de YouTube) ---
    runCatching {
        val wav = AppPaths.tempDir().resolve("smoke.wav")
        writeSineWav(wav, seconds = 4)
        val mpv = Mpv.create()
        mpv.setProperty("ao", "null")
        mpv.command("loadfile", wav.absolutePath, "replace")
        val deadline = System.currentTimeMillis() + 15_000
        var loaded = false
        while (System.currentTimeMillis() < deadline) {
            when (val e = mpv.waitEvent(1.0)) {
                is Mpv.Event.FileLoaded -> { loaded = true; break }
                is Mpv.Event.EndFile -> error("mpv EndFile ${e.reason} ${mpv.errorString(e.error)}")
                else -> {}
            }
        }
        check(loaded) { "nu s-a incarcat" }
        Thread.sleep(1500)
        val pos = mpv.getDouble("time-pos"); val dur = mpv.getDouble("duration")
        mpv.command("seek", "3.0", "absolute")
        var eof = false
        val d2 = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < d2) {
            val e = mpv.waitEvent(1.0)
            if (e is Mpv.Event.EndFile) { eof = e.reason == Mpv.EndReason.EOF; break }
        }
        mpv.destroy()
        "pos=$pos dur=$dur eof=$eof"
    }.onSuccess { ok("mpv-local", it) }.onFailure { fail("mpv-local", it) }

    System.getenv("SMOKE_SAMPLE_M4A")?.let { path ->
        runCatching {
            val src = java.io.File(path)
            val fixed = AppPaths.tempDir().resolve("sample-fixed.m4a")
            val defrag = Tagger.defragmentMp4(src, fixed)
            check(defrag) { "defragment a esuat" }
            val t = com.j.m3play.desktop.player.Track(
                id = "dQw4w9WgXcQ", title = "Test Titlu ăîșț", artists = listOf(com.j.m3play.desktop.player.TrackArtist("Artist Test")),
                album = "Album Test", year = 2024,
            )
            val cover = AppPaths.tempDir().resolve("sample.jpg")
            System.getenv("SMOKE_SAMPLE_JPG")?.let { java.io.File(it).copyTo(cover, overwrite = true) }
            val tagged = Tagger.writeTags(fixed, t, cover.takeIf { it.exists() })
            val info = Tagger.read(fixed)
            check(info?.title == t.title) { "titlul citit: ${info?.title}" }
            "srcSize=${src.length()} fixedSize=${fixed.length()} tag=$tagged dur=${info?.durationSec} art=${info?.artwork?.size} ytid=${info?.youtubeId}"
        }.onSuccess { ok("m4a-defrag+tag", it) }.onFailure { fail("m4a-defrag+tag", it) }
    }

    runCatching {
        check(com.j.m3play.desktop.core.Updater.isNewer("1.10.0", "1.9.3"))
        check(!com.j.m3play.desktop.core.Updater.isNewer("1.0.0", "1.0.0"))
        com.j.m3play.desktop.core.Updater.check(manual = true)
        "versiune=${com.j.m3play.desktop.core.APP_VERSION} stare=${com.j.m3play.desktop.core.Updater.state.value}"
    }.onSuccess { ok("updater", it) }.onFailure { fail("updater", it) }

    if (System.getenv("SMOKE_FIREFOX") == "1") {
        runCatching {
            val c = com.j.m3play.desktop.account.FirefoxImport.readYouTubeCookie() ?: error("nu am gasit cookie-ul")
            check(c.contains("SAPISID=abc")) { "cookie gresit: $c" }
            "cookie=${c.take(60)}"
        }.onSuccess { ok("firefox-import", it) }.onFailure { fail("firefox-import", it) }
    }

    println("\n===== REZUMAT =====")
    results.forEach { (k, v) -> println("$k: $v") }
    exitProcess(if (results.values.any { it.startsWith("FAIL") }) 1 else 0)
}

private fun writeSineWav(file: java.io.File, seconds: Int, rate: Int = 44100) {
    val samples = seconds * rate
    val data = java.nio.ByteBuffer.allocate(samples * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until samples) data.putShort((Math.sin(2 * Math.PI * 440 * i / rate) * 8000).toInt().toShort())
    val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + samples * 2); put("WAVE".toByteArray())
        put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
        put("data".toByteArray()); putInt(samples * 2)
    }
    file.writeBytes(header.array() + data.array())
}
