package com.j.m3play.desktop.player

import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.AppScope
import com.j.m3play.desktop.core.Log
import com.j.m3play.desktop.core.RepeatMode
import com.j.m3play.desktop.core.SettingsStore
import com.j.m3play.desktop.library.MediaLibrary
import com.j.m3play.desktop.library.NetworkMonitor
import com.j.m3play.desktop.youtube.StreamHeaders
import com.j.m3play.desktop.youtube.YTPlayerUtils
import com.j.m3play.innertube.YouTube
import com.j.m3play.innertube.models.WatchEndpoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

@Serializable
private data class SavedQueue(val tracks: List<Track>, val index: Int, val positionSec: Double)

object Player {
    private const val TAG = "Player"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    private val _index = MutableStateFlow(-1)
    val index: StateFlow<Int> = _index.asStateFlow()

    private val _current = MutableStateFlow<Track?>(null)
    val current: StateFlow<Track?> = _current.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _position = MutableStateFlow(0.0)
    val position: StateFlow<Double> = _position.asStateFlow()

    private val _duration = MutableStateFlow(0.0)
    val duration: StateFlow<Double> = _duration.asStateFlow()

    private val _volume = MutableStateFlow(SettingsStore.current.volume)
    val volume: StateFlow<Int> = _volume.asStateFlow()

    private val _repeat = MutableStateFlow(SettingsStore.current.repeatMode)
    val repeat: StateFlow<RepeatMode> = _repeat.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** Eroare fatala la pornirea motorului audio (ex. lipseste libmpv). */
    private val _engineError = MutableStateFlow<String?>(null)
    val engineError: StateFlow<String?> = _engineError.asStateFlow()

    private var mpv: Mpv? = null
    private var loadJob: Job? = null
    private var currentPlayback: YTPlayerUtils.PlaybackData? = null
    private var loadedId: String? = null
    private var retriedFor: String? = null
    private var pendingSeek: Double? = null

    private var radioEndpoint: WatchEndpoint? = null
    private var radioContinuation: String? = null
    private var extendingRadio = false

    // ------------------------------------------------------------------ pornire / oprire

    fun init() {
        try {
            mpv = Mpv.create().also { it.setProperty("volume", _volume.value.toString()) }
            startEventThread()
            startPositionPolling()
        } catch (t: Throwable) {
            Log.e(TAG, "Nu am putut porni mpv", t)
            _engineError.value = t.message ?: "Motorul audio nu a pornit"
        }
        restoreQueue()
    }

    private var eventThread: Thread? = null

    fun shutdown() {
        saveQueue()
        val m = mpv ?: return
        m.command("quit")
        runCatching { eventThread?.join(1500) }
        mpv = null
        m.destroy()
    }

    private fun startEventThread() {
        eventThread = Thread({
            while (true) {
                val m = mpv ?: break
                when (val ev = m.waitEvent(1.0)) {
                    is Mpv.Event.Shutdown -> break
                    is Mpv.Event.FileLoaded -> AppScope.launch {
                        _isLoading.value = false
                        pendingSeek?.let { seekTo(it); pendingSeek = null }
                    }
                    is Mpv.Event.EndFile -> AppScope.launch { onEndFile(ev) }
                    null -> Unit
                }
            }
        }, "mpv-events").apply { isDaemon = true; start() }
    }

    private fun startPositionPolling() {
        AppScope.launch {
            var tick = 0
            while (isActive) {
                val m = mpv
                if (m != null && loadedId != null) {
                    m.getDouble("time-pos")?.let { _position.value = it }
                    m.getDouble("duration")?.takeIf { it > 0 }?.let { _duration.value = it }
                    val idleActive = m.getFlag("idle-active") ?: false
                    val paused = (m.getFlag("pause") ?: true) || (idleActive && !_isLoading.value)
                    val idle = m.getFlag("core-idle") ?: true
                    val buffering = m.getFlag("paused-for-cache") ?: false
                    _isPlaying.value = !paused
                    if (!paused) _isLoading.value = buffering || (idle && _isLoading.value)
                    if (++tick % 40 == 0) saveQueue() // ~la 10 secunde
                }
                delay(250)
            }
        }
    }

    private fun onEndFile(ev: Mpv.Event.EndFile) {
        when (ev.reason) {
            Mpv.EndReason.EOF -> {
                _isPlaying.value = false
                next(auto = true)
            }
            Mpv.EndReason.ERROR -> {
                val track = _current.value ?: return
                val playback = currentPlayback
                Log.w(TAG, "Eroare la redare (${mpv?.errorString(ev.error)}) pentru ${track.title}")
                if (playback != null && retriedFor != track.id) {
                    // linkul a expirat sau a fost blocat: cerem altul o singura data
                    retriedFor = track.id
                    YTPlayerUtils.markStreamClientFailed(track.id, playback.streamUrl, 403)
                    pendingSeek = _position.value.takeIf { it > 1 }
                    play(_index.value, keepRetry = true)
                } else {
                    _error.value = "Nu am putut reda „${track.title}”"
                    _isLoading.value = false
                    AppScope.launch { delay(1500); next(auto = true) }
                }
            }
            else -> Unit
        }
    }

    // ------------------------------------------------------------------ redare

    private fun mpvLoad(source: String, headers: StreamHeaders?) {
        val m = mpv ?: run {
            _error.value = _engineError.value ?: "Motorul audio nu e pornit"
            _isLoading.value = false
            return
        }
        if (headers != null) {
            m.setProperty("user-agent", headers.userAgent)
            val extra = listOfNotNull(headers.origin?.let { "Origin: $it" }, headers.referer?.let { "Referer: $it" })
            m.setProperty("http-header-fields", extra.joinToString(","))
        } else {
            m.setProperty("http-header-fields", "")
        }
        m.command("loadfile", source, "replace")
        m.setProperty("pause", "no")
    }

    fun play(i: Int, keepRetry: Boolean = false) {
        val q = _queue.value
        if (i !in q.indices) return
        val track = q[i]
        loadJob?.cancel()
        if (!keepRetry) retriedFor = null
        _index.value = i
        _current.value = track
        _error.value = null
        _isLoading.value = true
        _position.value = 0.0
        _duration.value = (track.durationSec ?: 0).toDouble()
        currentPlayback = null
        loadedId = track.id
        MediaLibrary.protectedId = track.id

        loadJob = AppScope.launch {
            val local = MediaLibrary.localFileFor(track.id)
                ?: track.localPath?.let(::File)?.takeIf { it.exists() }
            if (local != null) {
                mpvLoad(local.absolutePath, null)
            } else if (!NetworkMonitor.isOnline) {
                _isLoading.value = false
                val nextOffline = (i + 1 until q.size).firstOrNull { isPlayableOffline(q[it]) }
                if (nextOffline != null) {
                    play(nextOffline)
                } else {
                    _error.value = "Ești offline și „${track.title}” nu e salvată"
                    mpv?.command("stop")
                }
                return@launch
            } else {
                val data = YTPlayerUtils.playerResponseForPlayback(
                    track.id,
                    quality = SettingsStore.current.audioQuality,
                ).getOrElse { t ->
                    Log.w(TAG, "Nu am gasit stream pentru ${track.title}", t)
                    NetworkMonitor.reportFailure()
                    _error.value = "Nu am putut reda „${track.title}”: ${t.message}"
                    _isLoading.value = false
                    delay(2000)
                    if (_index.value == i) next(auto = true)
                    return@launch
                }
                currentPlayback = data
                mpvLoad(data.streamUrl, data.headers)
                val withDuration = if (track.durationSec == null) {
                    data.videoDetails?.lengthSeconds?.toIntOrNull()?.let { d -> track.copy(durationSec = d) } ?: track
                } else track
                MediaLibrary.cacheInBackground(withDuration, data)
                // in istoricul contului, dupa ce melodia a rulat cateva secunde
                AppScope.launch {
                    delay(10_000)
                    if (_current.value?.id == track.id) com.j.m3play.desktop.account.HistorySync.register(track)
                }
            }
            saveQueue()
            maybeExtendRadio()
        }
    }

    fun isPlayableOffline(t: Track): Boolean =
        MediaLibrary.isAvailableOffline(t.id) || (t.localPath?.let { File(it).exists() } == true)

    fun togglePlayPause() {
        val m = mpv ?: return
        if (loadedId == null || (m.getFlag("idle-active") == true)) {
            if (_index.value in _queue.value.indices) {
                val resume = _position.value
                play(_index.value)
                if (resume > 2) pendingSeek = resume
            }
            return
        }
        m.command("cycle", "pause")
    }

    fun pause() { mpv?.setProperty("pause", "yes") }

    fun seekTo(seconds: Double) {
        mpv?.command("seek", String.format(Locale.US, "%.2f", seconds.coerceAtLeast(0.0)), "absolute")
        _position.value = seconds
    }

    fun setVolume(v: Int) {
        val vol = v.coerceIn(0, 100)
        _volume.value = vol
        mpv?.setProperty("volume", vol.toString())
        SettingsStore.update { it.copy(volume = vol) }
    }

    fun cycleRepeat() {
        val n = when (_repeat.value) { RepeatMode.OFF -> RepeatMode.ALL; RepeatMode.ALL -> RepeatMode.ONE; RepeatMode.ONE -> RepeatMode.OFF }
        _repeat.value = n
        SettingsStore.update { it.copy(repeatMode = n) }
    }

    fun next(auto: Boolean = false) {
        val q = _queue.value
        val i = _index.value
        if (auto && _repeat.value == RepeatMode.ONE && i in q.indices) { play(i); return }
        when {
            i + 1 < q.size -> play(i + 1)
            _repeat.value == RepeatMode.ALL && q.isNotEmpty() -> play(0)
            radioEndpoint != null -> AppScope.launch {
                maybeExtendRadio(force = true)
                if (_index.value + 1 < _queue.value.size) play(_index.value + 1) else stopAtEnd()
            }
            else -> stopAtEnd()
        }
    }

    private fun stopAtEnd() {
        if (!_isPlaying.value) {
            _isLoading.value = false
        }
    }

    fun previous() {
        if (_position.value > 3) { seekTo(0.0); return }
        val i = _index.value
        if (i > 0) play(i - 1) else seekTo(0.0)
    }

    // ------------------------------------------------------------------ coada

    /** Reda o lista (album, playlist, rezultate) incepand cu [start]. */
    fun playList(tracks: List<Track>, start: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        radioEndpoint = null
        radioContinuation = null
        val list = if (shuffle) tracks.shuffled() else tracks
        _queue.value = list
        play(if (shuffle) 0 else start.coerceIn(list.indices))
    }

    /** Reda o melodie si construieste automat un „radio” cu melodii asemanatoare. */
    fun playWithRadio(track: Track) {
        radioEndpoint = null
        radioContinuation = null
        _queue.value = listOf(track)
        play(0)
        if (!SettingsStore.current.autoRadio || track.isLocal || !NetworkMonitor.isOnline) return
        AppScope.launch {
            val endpoint = WatchEndpoint(videoId = track.id, playlistId = "RDAMVM${track.id}", params = "wAEB")
            YouTube.next(endpoint).onSuccess { result ->
                val extra = result.items.map { it.toTrack() }.filter { it.id != track.id }
                if (_queue.value.firstOrNull()?.id == track.id) {
                    _queue.value = (_queue.value + extra).distinctBy { it.id }
                    radioEndpoint = result.endpoint
                    radioContinuation = result.continuation
                    saveQueue()
                }
            }.onFailure { Log.w(TAG, "Radio indisponibil", it) }
        }
    }

    private suspend fun maybeExtendRadio(force: Boolean = false) {
        val endpoint = radioEndpoint ?: return
        val cont = radioContinuation ?: return
        if (extendingRadio || !NetworkMonitor.isOnline) return
        if (!force && _index.value < _queue.value.size - 3) return
        extendingRadio = true
        try {
            YouTube.next(endpoint, cont).onSuccess { r ->
                _queue.value = (_queue.value + r.items.map { it.toTrack() }).distinctBy { it.id }
                radioContinuation = r.continuation
            }
        } finally {
            extendingRadio = false
        }
    }

    fun playNext(track: Track) {
        val q = _queue.value.toMutableList()
        if (q.isEmpty()) { playWithRadio(track); return }
        val existing = q.indexOfFirst { it.id == track.id }
        var cur = _index.value
        if (existing >= 0 && existing != cur) {
            q.removeAt(existing)
            if (existing < cur) cur--
        }
        q.add((cur + 1).coerceAtMost(q.size), track)
        _queue.value = q.distinctBy { it.id }
        _index.value = cur
    }

    fun addToQueue(tracks: List<Track>) {
        if (_queue.value.isEmpty()) { playList(tracks); return }
        _queue.value = (_queue.value + tracks).distinctBy { it.id }
    }

    fun removeAt(i: Int) {
        val q = _queue.value.toMutableList()
        if (i !in q.indices || i == _index.value) return
        q.removeAt(i)
        if (i < _index.value) _index.value -= 1
        _queue.value = q
    }

    fun move(from: Int, to: Int) {
        val q = _queue.value.toMutableList()
        if (from !in q.indices || to !in q.indices || from == to) return
        val item = q.removeAt(from)
        q.add(to, item)
        val cur = _index.value
        _index.value = when {
            from == cur -> to
            from < cur && to >= cur -> cur - 1
            from > cur && to <= cur -> cur + 1
            else -> cur
        }
        _queue.value = q
    }

    fun shuffleUpcoming() {
        val q = _queue.value
        val i = _index.value
        if (i + 2 >= q.size) return
        _queue.value = q.take(i + 1) + q.drop(i + 1).shuffled()
    }

    fun clearUpcoming() {
        val i = _index.value
        _queue.value = _queue.value.take(i + 1)
        radioEndpoint = null
    }

    // ------------------------------------------------------------------ salvarea cozii

    private fun saveQueue() {
        runCatching {
            AppPaths.queueFile.writeText(
                json.encodeToString(SavedQueue.serializer(), SavedQueue(_queue.value.take(500), _index.value, _position.value)),
            )
        }
    }

    private fun restoreQueue() {
        runCatching {
            val f = AppPaths.queueFile
            if (!f.exists()) return
            val saved = json.decodeFromString(SavedQueue.serializer(), f.readText())
            if (saved.tracks.isEmpty()) return
            _queue.value = saved.tracks
            val i = saved.index.coerceIn(saved.tracks.indices)
            _index.value = i
            _current.value = saved.tracks[i]
            _position.value = saved.positionSec
            _duration.value = (saved.tracks[i].durationSec ?: 0).toDouble()
        }.onFailure { Log.w(TAG, "Nu am putut restaura coada", it) }
    }
}
