package com.j.m3play.desktop.player

import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.Log
import com.j.m3play.desktop.core.OsType
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File

/** Legatura minimala (JNA) la libmpv — API-ul C "client.h". */
@Suppress("FunctionName")
internal interface MpvLib : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_terminate_destroy(ctx: Pointer)
    fun mpv_set_option_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_set_property_string(ctx: Pointer, name: String, data: String): Int
    fun mpv_get_property(ctx: Pointer, name: String, format: Int, data: Pointer): Int
    fun mpv_command(ctx: Pointer, args: Array<String?>): Int
    fun mpv_wait_event(ctx: Pointer, timeout: Double): Pointer
    fun mpv_wakeup(ctx: Pointer)
    fun mpv_error_string(error: Int): String
}

/** Pe Linux, mpv cere LC_NUMERIC=C. */
@Suppress("FunctionName")
internal interface LibC : Library {
    fun setlocale(category: Int, locale: String): String?
}

class Mpv private constructor(private val lib: MpvLib, private val ctx: Pointer) {

    enum class EndReason { EOF, STOP, QUIT, ERROR, REDIRECT, UNKNOWN }

    sealed interface Event {
        data object FileLoaded : Event
        data class EndFile(val reason: EndReason, val error: Int) : Event
        data object Shutdown : Event
    }

    @Volatile private var destroyed = false

    fun command(vararg args: String): Int {
        if (destroyed) return -1
        val r = lib.mpv_command(ctx, arrayOf(*args, null))
        if (r < 0) Log.w(TAG, "mpv command ${args.toList()} -> ${lib.mpv_error_string(r)}")
        return r
    }

    fun setProperty(name: String, value: String): Int {
        if (destroyed) return -1
        return lib.mpv_set_property_string(ctx, name, value)
    }

    fun getDouble(name: String): Double? {
        if (destroyed) return null
        val mem = Memory(8)
        return if (lib.mpv_get_property(ctx, name, FORMAT_DOUBLE, mem) >= 0) mem.getDouble(0) else null
    }

    fun getFlag(name: String): Boolean? {
        if (destroyed) return null
        val mem = Memory(4)
        return if (lib.mpv_get_property(ctx, name, FORMAT_FLAG, mem) >= 0) mem.getInt(0) != 0 else null
    }

    /** Asteapta urmatorul eveniment; null daca nu a venit nimic in [timeout] secunde. */
    fun waitEvent(timeout: Double): Event? {
        if (destroyed) return Event.Shutdown
        val ev = lib.mpv_wait_event(ctx, timeout)
        return when (ev.getInt(0)) {
            EVENT_SHUTDOWN -> Event.Shutdown
            EVENT_FILE_LOADED -> Event.FileLoaded
            EVENT_END_FILE -> {
                // struct mpv_event { int event_id; int error; uint64 reply_userdata; void* data; }
                val data = ev.getPointer(16)
                val reason = data?.getInt(0) ?: -1
                val error = data?.getInt(4) ?: 0
                Event.EndFile(
                    when (reason) {
                        0 -> EndReason.EOF; 2 -> EndReason.STOP; 3 -> EndReason.QUIT
                        4 -> EndReason.ERROR; 5 -> EndReason.REDIRECT; else -> EndReason.UNKNOWN
                    },
                    error,
                )
            }
            else -> null
        }
    }

    fun errorString(code: Int): String = runCatching { lib.mpv_error_string(code) }.getOrDefault("eroare $code")

    fun destroy() {
        if (destroyed) return
        destroyed = true
        lib.mpv_terminate_destroy(ctx)
    }

    companion object {
        private const val TAG = "Mpv"
        private const val FORMAT_FLAG = 3
        private const val FORMAT_DOUBLE = 5
        private const val EVENT_SHUTDOWN = 1
        private const val EVENT_END_FILE = 7
        private const val EVENT_FILE_LOADED = 8

        private fun loadLibrary(): MpvLib {
            val options = mapOf(Library.OPTION_STRING_ENCODING to "UTF-8")
            val candidates = buildList {
                AppPaths.resourcesDir?.let { dir ->
                    add(File(dir, "libmpv-2.dll").absolutePath)
                    add(File(dir, "mpv-2.dll").absolutePath)
                }
                // pentru rulari din IDE / gradle run
                add(File("resources/windows/libmpv-2.dll").absolutePath)
                add(File("desktop/resources/windows/libmpv-2.dll").absolutePath)
                if (AppPaths.os == OsType.WINDOWS) add("libmpv-2") else {
                    add("mpv")
                    add("libmpv.so.2")
                    add("libmpv.so.1")
                }
            }
            var lastError: Throwable? = null
            for (c in candidates) {
                if (c.contains(File.separatorChar) && !File(c).exists()) continue
                try {
                    val lib = Native.load(c, MpvLib::class.java, options)
                    Log.i(TAG, "libmpv incarcat din $c")
                    return lib
                } catch (t: Throwable) {
                    lastError = t
                }
            }
            throw IllegalStateException(
                if (AppPaths.os == OsType.LINUX) "Nu am gasit libmpv. Instaleaza-l cu: sudo apt install libmpv2"
                else "Nu am gasit libmpv-2.dll langa aplicatie",
                lastError,
            )
        }

        fun create(): Mpv {
            if (AppPaths.os != OsType.WINDOWS) {
                runCatching { Native.load("c", LibC::class.java).setlocale(1 /* LC_NUMERIC */, "C") }
            }
            val lib = loadLibrary()
            val ctx = lib.mpv_create() ?: error("mpv_create a esuat")
            fun opt(k: String, v: String) {
                val r = lib.mpv_set_option_string(ctx, k, v)
                if (r < 0) Log.w(TAG, "optiune $k=$v -> ${lib.mpv_error_string(r)}")
            }
            opt("vid", "no")
            opt("video", "no")
            opt("audio-display", "no")
            opt("terminal", "no")
            opt("input-default-bindings", "no")
            opt("input-vo-keyboard", "no")
            opt("ytdl", "no")
            opt("idle", "yes")
            opt("keep-open", "no")
            opt("cache", "yes")
            opt("demuxer-max-bytes", "64MiB")
            opt("demuxer-readahead-secs", "60")
            opt("network-timeout", "20")
            opt("volume-max", "100")
            opt("audio-client-name", "M3Play")
            opt("title", "M3Play")
            val r = lib.mpv_initialize(ctx)
            if (r < 0) error("mpv_initialize: ${lib.mpv_error_string(r)}")
            return Mpv(lib, ctx)
        }
    }
}
