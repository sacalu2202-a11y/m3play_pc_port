package com.j.m3play.desktop.player

import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.Log
import com.j.m3play.desktop.core.OsType
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser
import javax.swing.SwingUtilities

/**
 * Tastele media de pe tastatura (Play/Pauza, Urmatoarea, Anterioara) — Windows.
 * Pe Linux se va folosi MPRIS intr-o versiune viitoare.
 */
object MediaKeys {
    private const val WM_HOTKEY = 0x0312
    private const val VK_MEDIA_NEXT_TRACK = 0xB0
    private const val VK_MEDIA_PREV_TRACK = 0xB1
    private const val VK_MEDIA_STOP = 0xB2
    private const val VK_MEDIA_PLAY_PAUSE = 0xB3

    fun start() {
        if (AppPaths.os != OsType.WINDOWS) return
        Thread({
            try {
                val user32 = User32.INSTANCE
                val keys = mapOf(1 to VK_MEDIA_PLAY_PAUSE, 2 to VK_MEDIA_NEXT_TRACK, 3 to VK_MEDIA_PREV_TRACK, 4 to VK_MEDIA_STOP)
                keys.forEach { (id, vk) ->
                    if (!user32.RegisterHotKey(null, id, 0, vk)) {
                        Log.w("MediaKeys", "Tasta media $vk e folosita deja de alta aplicatie")
                    }
                }
                val msg = WinUser.MSG()
                while (user32.GetMessage(msg, null, 0, 0) > 0) {
                    if (msg.message == WM_HOTKEY) {
                        val id = msg.wParam.toInt()
                        SwingUtilities.invokeLater {
                            when (id) {
                                1 -> Player.togglePlayPause()
                                2 -> Player.next()
                                3 -> Player.previous()
                                4 -> Player.pause()
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w("MediaKeys", "Tastele media nu sunt disponibile", t)
            }
        }, "media-keys").apply { isDaemon = true }.start()
    }
}
