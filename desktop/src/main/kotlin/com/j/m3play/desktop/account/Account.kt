package com.j.m3play.desktop.account

import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.AppScope
import com.j.m3play.desktop.core.Log
import com.j.m3play.desktop.core.OsType
import com.j.m3play.desktop.core.SettingsStore
import com.j.m3play.desktop.player.Track
import com.j.m3play.innertube.YouTube
import com.j.m3play.innertube.models.AccountInfo
import com.j.m3play.innertube.models.PlaylistItem
import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.Base64

@Serializable
private data class StoredAccount(
    val cookie: String,
    val visitorData: String? = null,
    val dataSyncId: String? = null,
    val name: String? = null,
    val email: String? = null,
    val avatar: String? = null,
)

data class AccountState(
    val loggedIn: Boolean = false,
    val name: String? = null,
    val email: String? = null,
    val avatar: String? = null,
)

/**
 * Contul YouTube Music. Datele de login (cookie-urile) sunt salvate local:
 * pe Windows criptate cu DPAPI (doar contul tau de Windows le poate citi),
 * pe Linux intr-un fisier accesibil doar utilizatorului.
 */
object Account {
    private const val TAG = "Account"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file: File get() = AppPaths.dataDir.resolve("account.dat")

    private val _state = MutableStateFlow(AccountState())
    val state: StateFlow<AccountState> = _state.asStateFlow()
    val isLoggedIn: Boolean get() = _state.value.loggedIn

    private var stored: StoredAccount? = null

    /** Visitor data asociat contului (daca exista), ca sa nu fie suprascris de cel anonim. */
    val visitorData: String? get() = stored?.visitorData

    fun init() {
        stored = load()
        stored?.let { apply(it) }
        if (stored != null) AppScope.launch { refreshInfo(); LikedSongs.refresh() }
    }

    private fun normalizeDataSyncId(raw: String?): String? = raw?.takeIf { it.isNotBlank() }?.let {
        it.takeIf { !it.contains("||") }
            ?: it.takeIf { it.endsWith("||") }?.substringBefore("||")
            ?: it.substringAfter("||")
    }

    private fun apply(acc: StoredAccount) {
        YouTube.cookie = acc.cookie
        YouTube.dataSyncId = normalizeDataSyncId(acc.dataSyncId)
        YouTube.useLoginForBrowse = true
        acc.visitorData?.takeIf { it.isNotBlank() }?.let { YouTube.visitorData = it }
        _state.value = AccountState(true, acc.name, acc.email, acc.avatar)
    }

    fun login(cookie: String, visitorData: String?, dataSyncId: String?) {
        val acc = StoredAccount(cookie, visitorData, dataSyncId)
        stored = acc
        apply(acc)
        save(acc)
        Log.i(TAG, "Conectat (cookie cu ${cookie.split(';').size} valori)")
        AppScope.launch {
            refreshInfo()
            LikedSongs.refresh()
            AccountLibrary.invalidate()
        }
        onAccountChanged?.invoke()
    }

    fun logout() {
        stored = null
        runCatching { file.delete() }
        YouTube.cookie = null
        YouTube.dataSyncId = null
        YouTube.useLoginForBrowse = false
        _state.value = AccountState()
        LikedSongs.clear()
        AccountLibrary.invalidate()
        LoginBrowser.clearCookies()
        // visitorData anonim nou
        AppScope.launch {
            YouTube.visitorData().getOrNull()?.let { v ->
                YouTube.visitorData = v
                SettingsStore.update { it.copy(visitorData = v) }
            }
        }
        onAccountChanged?.invoke()
        Log.i(TAG, "Deconectat")
    }

    /** Apelat la conectare/deconectare (ex. pentru a reincarca pagina Acasa). */
    @Volatile var onAccountChanged: (() -> Unit)? = null

    private suspend fun refreshInfo() {
        YouTube.accountInfo().onSuccess { info: AccountInfo ->
            _state.update { it.copy(name = info.name, email = info.email, avatar = info.thumbnailUrl) }
            stored = stored?.copy(name = info.name, email = info.email, avatar = info.thumbnailUrl)?.also { save(it) }
        }.onFailure { Log.w(TAG, "Nu am putut citi informatiile contului", it) }
    }

    // ------------------------------------------------------------------ stocare

    private fun save(acc: StoredAccount) {
        runCatching {
            val plain = json.encodeToString(StoredAccount.serializer(), acc).toByteArray(Charsets.UTF_8)
            val bytes = if (AppPaths.os == OsType.WINDOWS) {
                "DPAPI:".toByteArray() + Base64.getEncoder().encode(Crypt32Util.cryptProtectData(plain))
            } else plain
            file.writeBytes(bytes)
            if (AppPaths.os != OsType.WINDOWS) {
                runCatching { Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------")) }
            }
        }.onFailure { Log.e(TAG, "Nu am putut salva contul", it) }
    }

    private fun load(): StoredAccount? = runCatching {
        if (!file.exists()) return null
        val bytes = file.readBytes()
        val prefix = "DPAPI:".toByteArray()
        val plain = if (bytes.size > prefix.size && bytes.copyOfRange(0, prefix.size).contentEquals(prefix)) {
            Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(bytes.copyOfRange(prefix.size, bytes.size)))
        } else bytes
        json.decodeFromString(StoredAccount.serializer(), plain.toString(Charsets.UTF_8))
    }.getOrElse {
        Log.w(TAG, "Nu am putut citi contul salvat", it)
        null
    }
}

/** Melodiile apreciate (playlistul „LM”), ca butonul ❤ sa stie starea. */
object LikedSongs {
    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    fun clear() { _ids.value = emptySet() }

    suspend fun refresh() {
        if (!Account.isLoggedIn) return
        val all = LinkedHashSet<String>()
        YouTube.playlist("LM").onSuccess { page ->
            page.songs.forEach { all += it.id }
            var cont = page.songsContinuation ?: page.continuation
            var pages = 0
            while (cont != null && pages < 20) {
                val next = YouTube.playlistContinuation(cont).getOrNull() ?: break
                next.songs.forEach { all += it.id }
                cont = next.continuation
                pages++
            }
            _ids.value = all
        }.onFailure { Log.w("LikedSongs", "Nu am putut incarca melodiile apreciate", it) }
    }

    fun toggle(track: Track) {
        if (!Account.isLoggedIn || track.isLocal) return
        val like = track.id !in _ids.value
        _ids.update { if (like) it + track.id else it - track.id }
        AppScope.launch {
            YouTube.likeVideo(track.id, like).onFailure {
                Log.w("LikedSongs", "Like esuat", it)
                _ids.update { s -> if (like) s - track.id else s + track.id }
            }
        }
    }
}

/** Cache simplu pentru continutul bibliotecii din cont. */
object AccountLibrary {
    val playlists = MutableStateFlow<List<PlaylistItem>?>(null)
    val albums = MutableStateFlow<List<com.j.m3play.innertube.models.YTItem>?>(null)
    val artists = MutableStateFlow<List<com.j.m3play.innertube.models.YTItem>?>(null)
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    fun invalidate() {
        playlists.value = null
        albums.value = null
        artists.value = null
        error.value = null
    }

    suspend fun load(force: Boolean = false) {
        if (!Account.isLoggedIn || loading.value) return
        if (!force && playlists.value != null) return
        loading.value = true
        error.value = null
        try {
            YouTube.library("FEmusic_liked_playlists").onSuccess { p ->
                playlists.value = p.items.filterIsInstance<PlaylistItem>().filterNot { it.id == "LM" || it.id == "SE" }
            }.onFailure { error.value = it.message }
            YouTube.library("FEmusic_liked_albums").onSuccess { albums.value = it.items }
            YouTube.library("FEmusic_library_corpus_artists").onSuccess { artists.value = it.items }
        } finally {
            loading.value = false
        }
    }

    suspend fun editablePlaylists(): List<PlaylistItem> {
        if (playlists.value == null) load()
        return playlists.value.orEmpty().filter { it.isEditable }
    }
}

/** Trimite in istoricul contului melodia ascultata. */
object HistorySync {
    suspend fun register(track: Track) {
        if (!Account.isLoggedIn || track.isLocal || !SettingsStore.current.syncHistory) return
        val resp = YouTube.player(track.id, client = com.j.m3play.innertube.models.YouTubeClient.WEB_REMIX).getOrNull() ?: return
        val url = resp.playbackTracking?.videostatsPlaybackUrl?.baseUrl ?: return
        YouTube.registerPlayback(playbackTracking = url)
            .onSuccess { Log.d("History", "Inregistrat in istoric: ${track.title}") }
            .onFailure { Log.w("History", "Nu am putut inregistra in istoric", it) }
    }
}
