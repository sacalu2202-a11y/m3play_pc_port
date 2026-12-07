package com.j.m3play.desktop.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Scope global pentru lucru in fundal (retea, fisiere). */
val AppScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

object Log {
    private val fmt = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private var logFile: File? = null

    fun init(file: File) {
        logFile = file
        runCatching {
            // pastram doar ultimul log, ca sa nu creasca la nesfarsit
            if (file.exists() && file.length() > 2_000_000) file.delete()
        }
    }

    private fun write(level: String, tag: String, msg: String, t: Throwable? = null) {
        val line = "${LocalTime.now().format(fmt)} $level/$tag: $msg" +
            (t?.let { "\n" + it.stackTraceToString() } ?: "")
        println(line)
        runCatching { logFile?.appendText(line + "\n") }
    }

    fun d(tag: String, msg: String) = write("D", tag, msg)
    fun i(tag: String, msg: String) = write("I", tag, msg)
    fun w(tag: String, msg: String, t: Throwable? = null) = write("W", tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = write("E", tag, msg, t)
}

enum class OsType { WINDOWS, LINUX, MAC }

object AppPaths {
    val os: OsType = System.getProperty("os.name").lowercase().let {
        when {
            it.contains("win") -> OsType.WINDOWS
            it.contains("mac") -> OsType.MAC
            else -> OsType.LINUX
        }
    }

    private val home = File(System.getProperty("user.home"))

    /** Folderul cu datele aplicatiei (setari, cache, index). */
    val dataDir: File by lazy {
        val dir = when (os) {
            OsType.WINDOWS -> File(System.getenv("APPDATA") ?: home.resolve("AppData/Roaming").path, "M3PlayDesktop")
            OsType.MAC -> home.resolve("Library/Application Support/M3PlayDesktop")
            OsType.LINUX -> File(System.getenv("XDG_DATA_HOME") ?: home.resolve(".local/share").path, "m3play-desktop")
        }
        dir.apply { mkdirs() }
    }

    val defaultMusicDir: File get() = home.resolve("Music").resolve("M3Play")

    val settingsFile get() = dataDir.resolve("settings.json")
    val libraryFile get() = dataDir.resolve("library.json")
    val queueFile get() = dataDir.resolve("queue.json")
    val logFile get() = dataDir.resolve("m3play.log")

    fun cacheDir(): File = dataDir.resolve("cache").apply { mkdirs() }
    fun audioCacheDir(): File = cacheDir().resolve("audio").apply { mkdirs() }
    fun coverDir(): File = cacheDir().resolve("covers").apply { mkdirs() }
    fun lyricsDir(): File = cacheDir().resolve("lyrics").apply { mkdirs() }
    fun imageCacheDir(): File = cacheDir().resolve("images").apply { mkdirs() }
    fun tempDir(): File = cacheDir().resolve("tmp").apply { mkdirs() }

    /** Folderul cu resursele native incluse in aplicatie (ex. libmpv-2.dll). */
    val resourcesDir: File? get() = System.getProperty("compose.application.resources.dir")?.let(::File)
}

/** Curata un text ca sa poata fi folosit ca nume de fisier pe Windows si Linux. */
fun String.safeFileName(maxLength: Int = 120): String {
    val cleaned = replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimEnd('.', ' ')
    return cleaned.take(maxLength).ifBlank { "_" }
}

fun formatDuration(seconds: Long): String {
    if (seconds < 0) return "0:00"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}
