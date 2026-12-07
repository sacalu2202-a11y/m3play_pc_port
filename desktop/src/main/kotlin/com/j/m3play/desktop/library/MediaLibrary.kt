package com.j.m3play.desktop.library

import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.AppScope
import com.j.m3play.desktop.core.Log
import com.j.m3play.desktop.core.SettingsStore
import com.j.m3play.desktop.core.safeFileName
import com.j.m3play.desktop.player.Track
import com.j.m3play.desktop.player.TrackArtist
import com.j.m3play.desktop.youtube.StreamHeaders
import com.j.m3play.desktop.youtube.YTPlayerUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

@Serializable
enum class EntryKind { CACHE, DOWNLOAD, LOCAL }

@Serializable
data class LibraryEntry(
    val track: Track,
    val path: String,
    val kind: EntryKind,
    val size: Long,
    val addedAt: Long = System.currentTimeMillis(),
    val lastAccess: Long = System.currentTimeMillis(),
    val coverPath: String? = null,
)

@Serializable
private data class LibraryIndex(val entries: List<LibraryEntry> = emptyList())

data class DownloadState(val progress: Float, val status: Status, val error: String? = null, val title: String = "") {
    enum class Status { QUEUED, RUNNING, DONE, FAILED }
}

/**
 * Cache-ul automat (melodiile deja ascultate) + descarcarile permanente + fisierele locale scanate.
 * Totul e tinut intr-un index JSON simplu; fisierele audio sunt fisiere normale pe disc.
 */
object MediaLibrary {
    private const val TAG = "Library"
    private const val CHUNK = 2L * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _entries = MutableStateFlow<Map<String, LibraryEntry>>(emptyMap())
    val entries: StateFlow<Map<String, LibraryEntry>> = _entries.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads.asStateFlow()

    private val cachingNow = java.util.Collections.synchronizedSet(HashSet<String>())
    private val downloadQueue = Channel<Track>(Channel.UNLIMITED)
    private val saveMutex = Mutex()
    private var saveJob: Job? = null

    /** Id-ul melodiei care se reda acum — nu o stergem din cache. */
    @Volatile var protectedId: String? = null

    fun init() {
        load()
        AppScope.launch { for (track in downloadQueue) runDownload(track) }
        AppScope.launch {
            cleanupMissing()
            if (SettingsStore.current.scanDownloadDir) scanDownloadDir()
        }
    }

    // ---------------------------------------------------------------- index

    private fun load() {
        val f = AppPaths.libraryFile
        val idx = runCatching {
            if (f.exists()) json.decodeFromString(LibraryIndex.serializer(), f.readText()) else LibraryIndex()
        }.getOrElse {
            Log.e(TAG, "Index corupt, pornesc cu unul gol", it)
            LibraryIndex()
        }
        _entries.value = idx.entries.associateBy { it.track.id }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = AppScope.launch {
            delay(800)
            saveMutex.withLock {
                runCatching {
                    val tmp = AppPaths.libraryFile.resolveSibling("library.json.tmp")
                    tmp.writeText(json.encodeToString(LibraryIndex.serializer(), LibraryIndex(_entries.value.values.toList())))
                    Files.move(tmp.toPath(), AppPaths.libraryFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }.onFailure { Log.e(TAG, "Nu am putut salva indexul", it) }
            }
        }
    }

    private fun put(entry: LibraryEntry) {
        _entries.update { it + (entry.track.id to entry) }
        scheduleSave()
    }

    private fun remove(id: String) {
        _entries.update { it - id }
        scheduleSave()
    }

    private fun cleanupMissing() {
        val missing = _entries.value.values.filter { !File(it.path).exists() }
        if (missing.isNotEmpty()) {
            _entries.update { m -> m - missing.map { it.track.id }.toSet() }
            scheduleSave()
        }
    }

    // ---------------------------------------------------------------- interogari

    /** Fisierul local pentru o melodie (descarcata, din cache sau locala), daca exista. */
    fun localFileFor(id: String): File? {
        val e = _entries.value[id] ?: return null
        val f = File(e.path)
        if (!f.exists()) {
            remove(id)
            return null
        }
        if (e.kind == EntryKind.CACHE) {
            _entries.update { it + (id to e.copy(lastAccess = System.currentTimeMillis())) }
            scheduleSave()
        }
        return f
    }

    fun isAvailableOffline(id: String): Boolean = _entries.value[id]?.let { File(it.path).exists() } == true

    fun coverFor(id: String): File? = _entries.value[id]?.coverPath?.let(::File)?.takeIf { it.exists() }

    fun cacheSizeBytes(): Long = _entries.value.values.filter { it.kind == EntryKind.CACHE }.sumOf { it.size }

    // ---------------------------------------------------------------- descarcare HTTP

    /** Descarca un stream in bucati (cererile mari fara Range sunt incetinite de YouTube). */
    internal suspend fun fetchToFile(
        url: String,
        headers: StreamHeaders,
        dest: File,
        onProgress: (Float) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        dest.parentFile?.mkdirs()
        RandomAccessFile(dest, "rw").use { raf ->
            raf.setLength(0)
            var start = 0L
            var total = -1L
            while (total < 0 || start < total) {
                val end = start + CHUNK - 1
                var attempt = 0
                while (true) {
                    try {
                        val req = Request.Builder().url(url).get()
                            .header("Range", "bytes=$start-$end")
                            .apply { headers.asMap().forEach { (k, v) -> header(k, v) } }
                            .build()
                        YTPlayerUtils.httpClient.newCall(req).execute().use { resp ->
                            if (resp.code == 416 && total < 0 && start > 0) { total = start; return@use }
                            if (!resp.isSuccessful) throw HttpException(resp.code)
                            val range = resp.header("Content-Range")
                            if (range != null) {
                                total = range.substringAfterLast('/').toLongOrNull() ?: total
                            } else if (resp.code == 200) {
                                total = resp.body.contentLength().takeIf { it > 0 } ?: -1L
                            }
                            val body = resp.body.byteStream()
                            raf.seek(start)
                            val buf = ByteArray(64 * 1024)
                            var read: Int
                            var got = 0L
                            while (body.read(buf).also { read = it } != -1) {
                                raf.write(buf, 0, read)
                                got += read
                            }
                            start += got
                            if (resp.code == 200) total = start // serverul a trimis tot
                            if (got == 0L && total < 0) total = start
                        }
                        break
                    } catch (e: HttpException) {
                        throw e
                    } catch (e: IOException) {
                        if (++attempt >= 4) throw e
                        delay(800L * attempt)
                    }
                }
                if (total > 0) onProgress((start.toFloat() / total).coerceIn(0f, 1f))
            }
        }
    }

    class HttpException(val code: Int) : IOException("HTTP $code")

    private suspend fun fetchCover(track: Track, dest: File): File? = withContext(Dispatchers.IO) {
        if (dest.exists() && dest.length() > 0) return@withContext dest
        val url = track.thumbnail ?: return@withContext null
        runCatching {
            YTPlayerUtils.httpClient.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                dest.parentFile?.mkdirs()
                dest.outputStream().use { r.body.byteStream().copyTo(it) }
                dest
            }
        }.getOrNull()
    }

    private fun coverFile(id: String) = AppPaths.coverDir().resolve(id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".jpg")

    // ---------------------------------------------------------------- cache automat

    /** Salveaza in cache melodia care tocmai se reda (in fundal, o singura data). */
    fun cacheInBackground(track: Track, data: YTPlayerUtils.PlaybackData) {
        val s = SettingsStore.current
        if (!s.cacheEnabled || track.isLocal) return
        if (_entries.value.containsKey(track.id)) return
        if (!cachingNow.add(track.id)) return
        AppScope.launch {
            try {
                val ext = if (data.isOpus) "webm" else "m4a"
                val tmp = AppPaths.tempDir().resolve("${track.id}.$ext.part")
                fetchToFile(data.streamUrl, data.headers, tmp)
                val dest = AppPaths.audioCacheDir().resolve("${track.id}.$ext")
                Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                val cover = fetchCover(track, coverFile(track.id))
                put(LibraryEntry(track, dest.absolutePath, EntryKind.CACHE, dest.length(), coverPath = cover?.absolutePath))
                Log.i(TAG, "In cache: ${track.title} (${dest.length() / 1024} KB)")
                enforceCacheLimit()
            } catch (t: Throwable) {
                Log.w(TAG, "Nu am putut pune in cache ${track.title}", t)
                if (t is HttpException && t.code == 403) YTPlayerUtils.markStreamClientFailed(track.id, data.streamUrl, 403)
            } finally {
                cachingNow.remove(track.id)
            }
        }
    }

    fun enforceCacheLimit() {
        val limitGb = SettingsStore.current.cacheLimitGb
        if (limitGb <= 0) return
        val limit = limitGb.toLong() * 1024 * 1024 * 1024
        val cached = _entries.value.values.filter { it.kind == EntryKind.CACHE }.sortedBy { it.lastAccess }
        var total = cached.sumOf { it.size }
        for (e in cached) {
            if (total <= limit) break
            if (e.track.id == protectedId) continue
            File(e.path).delete()
            e.coverPath?.let { cp -> if (_entries.value.values.none { it !== e && it.coverPath == cp }) File(cp).delete() }
            remove(e.track.id)
            total -= e.size
        }
    }

    fun clearCache() {
        _entries.value.values.filter { it.kind == EntryKind.CACHE && it.track.id != protectedId }.forEach {
            File(it.path).delete()
            remove(it.track.id)
        }
    }

    // ---------------------------------------------------------------- descarcari permanente

    fun download(tracks: List<Track>) {
        tracks.filter { !it.isLocal }.forEach { t ->
            val existing = _entries.value[t.id]
            if (existing?.kind == EntryKind.DOWNLOAD && File(existing.path).exists()) return@forEach
            val st = _downloads.value[t.id]?.status
            if (st == DownloadState.Status.QUEUED || st == DownloadState.Status.RUNNING) return@forEach
            _downloads.update { it + (t.id to DownloadState(0f, DownloadState.Status.QUEUED, title = t.title)) }
            downloadQueue.trySend(t)
        }
    }

    private fun setDownload(id: String, state: DownloadState) =
        _downloads.update { it + (id to state.copy(title = state.title.ifEmpty { it[id]?.title.orEmpty() })) }

    private fun uniqueFile(dir: File, base: String, ext: String): File {
        var f = dir.resolve("$base.$ext")
        var i = 2
        while (f.exists()) f = dir.resolve("$base ($i).$ext").also { i++ }
        return f
    }

    private suspend fun runDownload(track: Track) {
        val id = track.id
        setDownload(id, DownloadState(0f, DownloadState.Status.RUNNING))
        val tmpDir = AppPaths.tempDir()
        val raw = tmpDir.resolve("$id.download")
        val fixed = tmpDir.resolve("$id.fixed.m4a")
        try {
            val cached = _entries.value[id]?.takeIf { it.kind == EntryKind.CACHE && File(it.path).exists() }
            val isM4a: Boolean
            if (cached != null && cached.path.endsWith(".m4a")) {
                // e deja in cache in format M4A: doar il copiem, fara sa descarcam din nou
                File(cached.path).copyTo(raw, overwrite = true)
                isM4a = true
                setDownload(id, DownloadState(0.8f, DownloadState.Status.RUNNING))
            } else {
                if (!NetworkMonitor.isOnline) throw IOException("Fara internet")
                val data = YTPlayerUtils.playerResponseForPlayback(id, preferM4a = true).getOrThrow()
                isM4a = !data.isOpus
                fetchToFile(data.streamUrl, data.headers, raw) { p ->
                    setDownload(id, DownloadState(p * 0.9f, DownloadState.Status.RUNNING))
                }
            }

            val cover = fetchCover(track, coverFile(id))
            val s = SettingsStore.current
            val artistDir = (track.artists.firstOrNull()?.name ?: "Artist necunoscut").safeFileName(80)
            val albumDir = (track.album ?: "Single-uri").safeFileName(80)
            val dir = File(s.downloadDir).resolve(artistDir).resolve(albumDir).apply { mkdirs() }
            val base = track.title.safeFileName(120)

            val target: File
            if (isM4a) {
                val source = if (Tagger.defragmentMp4(raw, fixed)) fixed else raw
                Tagger.writeTags(source, track, cover)
                target = uniqueFile(dir, base, "m4a")
                Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } else {
                // nu exista varianta M4A pentru aceasta melodie: pastram fisierul original (WebM/Opus)
                target = uniqueFile(dir, base, "webm")
                Files.move(raw.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }

            // daca era in cache, il scoatem de acolo (acum e descarcat permanent)
            cached?.let { File(it.path).delete() }
            put(LibraryEntry(track, target.absolutePath, EntryKind.DOWNLOAD, target.length(), coverPath = cover?.absolutePath))
            setDownload(id, DownloadState(1f, DownloadState.Status.DONE))
            Log.i(TAG, "Descarcat: ${target.absolutePath}")
        } catch (t: Throwable) {
            Log.w(TAG, "Descarcarea a esuat pentru ${track.title}", t)
            setDownload(id, DownloadState(0f, DownloadState.Status.FAILED, t.message))
        } finally {
            raw.delete()
            fixed.delete()
        }
    }

    fun delete(id: String) {
        val e = _entries.value[id] ?: return
        File(e.path).delete()
        remove(id)
        _downloads.update { it - id }
    }

    // ---------------------------------------------------------------- scanare folder

    private val audioExt = setOf("m4a", "mp3", "flac", "opus", "ogg", "webm", "wav", "aac", "wma")

    private fun localId(path: String): String {
        val md = MessageDigest.getInstance("SHA-1").digest(path.lowercase().toByteArray())
        return "local:" + md.take(8).joinToString("") { "%02x".format(it) }
    }

    /** Cauta fisiere audio in folderul de descarcari care nu sunt inca in biblioteca. */
    suspend fun scanDownloadDir() = withContext(Dispatchers.IO) {
        val root = File(SettingsStore.current.downloadDir)
        if (!root.isDirectory) return@withContext
        val knownPaths = _entries.value.values.map { File(it.path).absolutePath.lowercase() }.toHashSet()
        var added = 0
        root.walkTopDown().maxDepth(5)
            .filter { it.isFile && it.extension.lowercase() in audioExt }
            .filter { it.absolutePath.lowercase() !in knownPaths }
            .forEach { file ->
                val info = Tagger.read(file)
                val ytId = info?.youtubeId
                val id = ytId?.takeIf { !_entries.value.containsKey(it) } ?: localId(file.absolutePath)
                var coverPath: String? = null
                info?.artwork?.let { bytes ->
                    val cf = coverFile(id)
                    runCatching { cf.writeBytes(bytes); coverPath = cf.absolutePath }
                }
                val track = Track(
                    id = id,
                    title = info?.title ?: file.nameWithoutExtension,
                    artists = info?.artist?.let { listOf(TrackArtist(it)) } ?: emptyList(),
                    album = info?.album,
                    durationSec = info?.durationSec,
                    year = info?.year,
                    localPath = file.absolutePath,
                )
                put(
                    LibraryEntry(
                        track, file.absolutePath,
                        if (ytId != null && id == ytId) EntryKind.DOWNLOAD else EntryKind.LOCAL,
                        file.length(), coverPath = coverPath,
                    ),
                )
                added++
            }
        if (added > 0) Log.i(TAG, "Scanare: am adaugat $added fisiere")
    }
}
