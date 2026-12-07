package com.j.m3play.desktop.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class AudioQualitySetting { AUTO, HIGHEST, HIGH, LOW }

@Serializable
enum class DownloadFormat { M4A, OPUS }

@Serializable
enum class RepeatMode { OFF, ALL, ONE }

@Serializable
data class Settings(
    val cacheEnabled: Boolean = true,
    /** Limita cache-ului in GB; 0 = nelimitat. */
    val cacheLimitGb: Int = 4,
    val downloadFormat: DownloadFormat = DownloadFormat.M4A,
    val downloadDir: String = AppPaths.defaultMusicDir.absolutePath,
    val audioQuality: AudioQualitySetting = AudioQualitySetting.AUTO,
    val volume: Int = 80,
    val pureBlack: Boolean = false,
    val dynamicColors: Boolean = true,
    val visitorData: String? = null,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val autoRadio: Boolean = true,
    val mediaKeys: Boolean = true,
    val scanDownloadDir: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val syncHistory: Boolean = true,
    val lastUpdateCheck: Long = 0L,
    val skippedVersion: String? = null,
    /** Ultima versiune noua gasita (ca bannerul sa apara si intre verificari). */
    val cachedLatestVersion: String? = null,
)

object SettingsStore {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state.asStateFlow()
    val current: Settings get() = _state.value

    private fun load(): Settings = runCatching {
        val f = AppPaths.settingsFile
        if (f.exists()) json.decodeFromString(Settings.serializer(), f.readText()) else Settings()
    }.getOrElse {
        Log.w("Settings", "Nu am putut citi setarile, folosesc valorile implicite", it)
        Settings()
    }

    @Synchronized
    fun update(block: (Settings) -> Settings) {
        val new = block(_state.value)
        if (new == _state.value) return
        _state.value = new
        runCatching {
            val tmp = AppPaths.settingsFile.resolveSibling("settings.json.tmp")
            tmp.writeText(json.encodeToString(Settings.serializer(), new))
            tmp.copyTo(AppPaths.settingsFile, overwrite = true)
            tmp.delete()
        }.onFailure { Log.e("Settings", "Nu am putut salva setarile", it) }
    }
}
