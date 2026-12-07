/*
 * Portat din M3Play (com.j.m3play.utils.YTPlayerUtils) — GPL-3.0.
 * Diferente fata de original: fara ConnectivityManager / ExoPlayer / Timber.
 */
package com.j.m3play.desktop.youtube

import com.j.m3play.desktop.core.AudioQualitySetting
import com.j.m3play.desktop.core.Log
import com.j.m3play.innertube.NewPipeUtils
import com.j.m3play.innertube.YouTube
import com.j.m3play.innertube.models.YouTubeClient
import com.j.m3play.innertube.models.YouTubeClient.Companion.ANDROID_CREATOR
import com.j.m3play.innertube.models.YouTubeClient.Companion.ANDROID_MUSIC
import com.j.m3play.innertube.models.YouTubeClient.Companion.ANDROID_TESTSUITE
import com.j.m3play.innertube.models.YouTubeClient.Companion.ANDROID_UNPLUGGED
import com.j.m3play.innertube.models.YouTubeClient.Companion.ANDROID_VR_1_43_32
import com.j.m3play.innertube.models.YouTubeClient.Companion.ANDROID_VR_1_61_48
import com.j.m3play.innertube.models.YouTubeClient.Companion.ANDROID_VR_NO_AUTH
import com.j.m3play.innertube.models.YouTubeClient.Companion.IOS
import com.j.m3play.innertube.models.YouTubeClient.Companion.IOS_MUSIC
import com.j.m3play.innertube.models.YouTubeClient.Companion.IPADOS
import com.j.m3play.innertube.models.YouTubeClient.Companion.MOBILE
import com.j.m3play.innertube.models.YouTubeClient.Companion.TVHTML5
import com.j.m3play.innertube.models.YouTubeClient.Companion.TVHTML5_SIMPLY_EMBEDDED_PLAYER
import com.j.m3play.innertube.models.YouTubeClient.Companion.VISIONOS
import com.j.m3play.innertube.models.YouTubeClient.Companion.WEB
import com.j.m3play.innertube.models.YouTubeClient.Companion.WEB_CREATOR
import com.j.m3play.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.j.m3play.innertube.models.response.PlayerResponse
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Antetele HTTP necesare pentru a reda / descarca un stream YouTube. */
data class StreamHeaders(val userAgent: String, val origin: String?, val referer: String?) {
    fun asMap(): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        origin?.let { put("Origin", it) }
        referer?.let { put("Referer", it) }
    }

    companion object {
        fun forUrl(url: String, fallbackUserAgent: String = YouTubeClient.ANDROID_VR_NO_AUTH.userAgent): StreamHeaders {
            val c = url.toHttpUrlOrNull()?.queryParameter("c")?.trim().orEmpty()
            val ua = StreamClientUtils.resolveUserAgent(c).ifEmpty { fallbackUserAgent }
            val or = StreamClientUtils.resolveOriginReferer(c)
            return StreamHeaders(ua, or.origin, or.referer)
        }
    }
}

object YTPlayerUtils {
    private const val TAG = "YTPlayerUtils"
    private const val FAILED_CLIENT_BACKOFF_MS = 10 * 60 * 1000L

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val MAIN_CLIENT: YouTubeClient = WEB_REMIX

    private val STREAM_FALLBACK_CLIENTS: Array<YouTubeClient> = arrayOf(
        IOS, MOBILE, ANDROID_MUSIC, IOS_MUSIC, ANDROID_VR_NO_AUTH, ANDROID_VR_1_61_48, ANDROID_VR_1_43_32,
        ANDROID_CREATOR, ANDROID_TESTSUITE, ANDROID_UNPLUGGED, IPADOS, VISIONOS, TVHTML5,
        TVHTML5_SIMPLY_EMBEDDED_PLAYER, WEB, WEB_CREATOR, WEB_REMIX,
    )

    private data class CachedStreamUrl(val url: String, val expiresAtMs: Long)

    private val streamUrlCache = ConcurrentHashMap<String, CachedStreamUrl>()
    private val failedStreamClientsUntil = ConcurrentHashMap<String, Long>()

    data class PlaybackData(
        val audioConfig: PlayerResponse.PlayerConfig.AudioConfig?,
        val videoDetails: PlayerResponse.VideoDetails?,
        val format: PlayerResponse.StreamingData.Format,
        val streamUrl: String,
        val streamExpiresInSeconds: Int,
    ) {
        val headers: StreamHeaders get() = StreamHeaders.forUrl(streamUrl)
        val mimeType: String get() = format.mimeType
        val isOpus: Boolean get() = format.mimeType.contains("opus", true) || format.mimeType.contains("webm", true)
    }

    fun invalidateCachedStreamUrls(videoId: String) {
        streamUrlCache.keys.removeIf { it.startsWith("$videoId:") }
    }

    fun markStreamClientFailed(videoId: String, streamUrl: String, httpStatusCode: Int?) {
        if (httpStatusCode != 403) return
        val c = streamUrl.toHttpUrlOrNull()?.queryParameter("c")?.trim()?.uppercase(Locale.US).orEmpty()
        if (c.isEmpty()) return
        failedStreamClientsUntil["$videoId:$c"] = System.currentTimeMillis() + FAILED_CLIENT_BACKOFF_MS
        invalidateCachedStreamUrls(videoId)
    }

    private fun isStreamClientTemporarilyBlocked(videoId: String, clientKey: String): Boolean {
        val key = "$videoId:${clientKey.uppercase(Locale.US)}"
        val until = failedStreamClientsUntil[key] ?: return false
        if (until <= System.currentTimeMillis()) {
            failedStreamClientsUntil.remove(key)
            return false
        }
        return true
    }

    /**
     * Gaseste un stream audio care merge pentru [videoId].
     * @param preferM4a daca e true, evita Opus (folosit la descarcari, ca fisierul sa poata primi taguri).
     */
    suspend fun playerResponseForPlayback(
        videoId: String,
        playlistId: String? = null,
        quality: AudioQualitySetting = AudioQualitySetting.AUTO,
        preferM4a: Boolean = false,
    ): Result<PlaybackData> = runCatching {
        val avoid = if (preferM4a) setOf("opus") else emptySet()
        val attempts = when (quality) {
            AudioQualitySetting.HIGHEST, AudioQualitySetting.AUTO -> listOf(AudioQualitySetting.HIGHEST, AudioQualitySetting.HIGH)
            else -> listOf(quality)
        }
        var lastError: Throwable? = null
        for (attempt in attempts) {
            val r = runCatching { playerResponseForPlaybackOnce(videoId, playlistId, attempt, avoid) }
            if (r.isSuccess) return@runCatching r.getOrThrow()
            lastError = r.exceptionOrNull()
        }
        if (preferM4a) {
            // daca nu exista M4A, acceptam orice format
            return@runCatching playerResponseForPlaybackOnce(videoId, playlistId, AudioQualitySetting.HIGH, emptySet())
        }
        throw lastError ?: IllegalStateException("Nu am gasit niciun stream")
    }

    private suspend fun playerResponseForPlaybackOnce(
        videoId: String,
        playlistId: String?,
        quality: AudioQualitySetting,
        avoidCodecs: Set<String>,
    ): PlaybackData {
        val signatureTimestamp = NewPipeUtils.getSignatureTimestamp(videoId)
            .onFailure { Log.w(TAG, "Nu am putut obtine signatureTimestamp", it) }
            .getOrNull()

        val isLoggedIn = YouTube.cookie != null
        val preferred = ANDROID_VR_NO_AUTH
        val metadataClient = preferred

        val metadataResponse = YouTube.player(videoId, playlistId, metadataClient, signatureTimestamp).getOrThrow()
        val audioConfig = metadataResponse.playerConfig?.audioConfig
        val videoDetails = metadataResponse.videoDetails
        val expectedDurationMs = videoDetails?.lengthSeconds?.toLongOrNull()?.takeIf { it > 0 }?.times(1000L)

        val ordered = (
            if (isLoggedIn) STREAM_FALLBACK_CLIENTS.filter { it.loginSupported } + STREAM_FALLBACK_CLIENTS.filterNot { it.loginSupported }
            else STREAM_FALLBACK_CLIENTS.toList()
            )
        val streamClients = buildList {
            add(preferred)
            addAll(ordered)
            add(MAIN_CLIENT)
        }.distinct().filterNot { isStreamClientTemporarilyBlocked(videoId, it.clientName) }

        val botDetected = mutableSetOf<String>()
        var lastReason: String? = null

        for (client in streamClients) {
            if (client != MAIN_CLIENT && client.loginRequired && !isLoggedIn) continue

            val response = if (client == metadataClient) metadataResponse
            else YouTube.player(videoId, playlistId, client, signatureTimestamp).getOrNull()
            response ?: continue

            if (response.playabilityStatus.status != "OK") {
                val reason = response.playabilityStatus.reason.orEmpty()
                lastReason = reason
                if (isBotDetectionError(reason)) botDetected += client.clientName
                Log.w(TAG, "${client.clientName}: status ${response.playabilityStatus.status} ($reason)")
                continue
            }

            val candidates = selectAudioFormatCandidates(response, quality, avoidCodecs)
            if (candidates.isEmpty()) continue

            for (candidate in candidates.asSequence().take(6)) {
                if (isLoggedIn && expectedDurationMs != null && isLikelyPreview(candidate, expectedDurationMs)) continue
                val cacheKey = "$videoId:${candidate.itag}"
                val cached = streamUrlCache[cacheKey]
                val url = if (cached != null && cached.expiresAtMs > System.currentTimeMillis()) cached.url
                else findUrlOrNull(candidate, videoId, client)
                url ?: continue

                val expires = response.streamingData?.expiresInSeconds ?: continue
                if (!validateStatus(url, client.userAgent)) {
                    Log.w(TAG, "Stream invalid pentru ${client.clientName}, incerc urmatorul")
                    break
                }
                Log.i(TAG, "Stream gasit: ${client.clientName} ${candidate.mimeType} @ ${candidate.bitrate}bps")
                streamUrlCache[cacheKey] = CachedStreamUrl(url, System.currentTimeMillis() + expires * 1000L)
                return PlaybackData(audioConfig, videoDetails, candidate, url, expires)
            }
        }

        if (botDetected.isNotEmpty()) throw IllegalStateException("YouTube cere confirmarea ca nu esti robot (${botDetected.joinToString()})")
        throw IllegalStateException(lastReason?.takeIf { it.isNotBlank() } ?: "Nu am gasit un stream redabil")
    }

    private fun selectAudioFormatCandidates(
        playerResponse: PlayerResponse,
        quality: AudioQualitySetting,
        avoidCodecs: Set<String>,
    ): List<PlayerResponse.StreamingData.Format> {
        val audioFormats = playerResponse.streamingData?.adaptiveFormats
            ?.asSequence()
            ?.filter { it.isAudio && it.bitrate > 0 }
            ?.filter { it.url != null || it.signatureCipher != null || it.cipher != null }
            ?.filter { f -> extractCodec(f.mimeType)?.lowercase()?.let { c -> avoidCodecs.none { c.contains(it) } } ?: true }
            ?.toList()
            .orEmpty()
        if (audioFormats.isEmpty()) return emptyList()

        val target = when (quality) {
            AudioQualitySetting.LOW -> 70_000
            AudioQualitySetting.HIGH -> 160_000
            AudioQualitySetting.HIGHEST, AudioQualitySetting.AUTO -> 320_000
        }
        val preferHigher = compareByDescending<PlayerResponse.StreamingData.Format> { it.url != null }
            .thenByDescending { it.bitrate }
            .thenByDescending { codecRank(extractCodec(it.mimeType)) }
        val preferLower = compareByDescending<PlayerResponse.StreamingData.Format> { it.url != null }
            .thenBy { it.bitrate }
            .thenByDescending { codecRank(extractCodec(it.mimeType)) }

        val below = audioFormats.filter { it.bitrate <= target }
        return if (below.isNotEmpty()) below.sortedWith(preferHigher)
        else audioFormats.sortedWith(preferLower)
    }

    private fun extractCodec(mimeType: String): String? =
        Regex("""codecs="([^"]+)"""").find(mimeType)?.groupValues?.getOrNull(1)?.split(",")?.firstOrNull()?.trim()

    private fun codecRank(codec: String?): Int = when {
        codec.isNullOrBlank() -> 0
        codec.contains("opus", true) -> 3
        codec.contains("mp4a", true) -> 2
        else -> 1
    }

    private fun isLikelyPreview(format: PlayerResponse.StreamingData.Format, expectedDurationMs: Long): Boolean {
        val approx = format.approxDurationMs?.toLongOrNull() ?: return false
        if (expectedDurationMs < 90_000L) return false
        return approx in 1L..(minOf(90_000L, expectedDurationMs * 9L / 10L))
    }

    private fun validateStatus(url: String, userAgent: String): Boolean = try {
        val headers = StreamHeaders.forUrl(url, userAgent)
        val request = Request.Builder().get().url(url).header("Range", "bytes=0-0")
            .apply { headers.asMap().forEach { (k, v) -> header(k, v) } }
            .build()
        val code = httpClient.newCall(request).execute().use { it.code }
        code in 200..399 || code == 416
    } catch (e: Exception) {
        Log.w(TAG, "Validarea stream-ului a esuat", e)
        false
    }

    private fun findUrlOrNull(format: PlayerResponse.StreamingData.Format, videoId: String, client: YouTubeClient): String? {
        val url = NewPipeUtils.getStreamUrl(format, videoId, client)
            .onFailure { Log.w(TAG, "Nu am putut obtine URL-ul stream-ului", it) }
            .getOrNull() ?: return null
        return StreamClientUtils.patchClientVersion(url, client.clientVersion)
    }

    private fun isBotDetectionError(reason: String): Boolean {
        val lower = reason.lowercase(Locale.US)
        return "bot" in lower || "unusual traffic" in lower || "automated" in lower ||
            ("confirm" in lower && "not a" in lower) || "not a robot" in lower
    }
}
