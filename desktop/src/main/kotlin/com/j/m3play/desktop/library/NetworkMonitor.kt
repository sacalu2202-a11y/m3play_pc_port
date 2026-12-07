package com.j.m3play.desktop.library

import com.j.m3play.desktop.core.AppScope
import com.j.m3play.desktop.core.Log
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket

/** Detecteaza daca avem internet (verifica periodic conexiunea la YouTube Music). */
object NetworkMonitor {
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()
    val isOnline: Boolean get() = _online.value

    private var job: Job? = null

    fun start() {
        if (job != null) return
        java.security.Security.setProperty("networkaddress.cache.negative.ttl", "2")
        job = AppScope.launch {
            while (isActive) {
                check()
                delay(if (_online.value) 15_000 else 4_000)
            }
        }
    }

    /** Apelat cand o cerere de retea esueaza, ca sa reverificam imediat. */
    fun reportFailure() {
        AppScope.launch { check() }
    }

    private fun check() {
        val ok = probe("music.youtube.com") || probe("www.google.com")
        if (ok != _online.value) {
            Log.i("Network", if (ok) "Internet disponibil" else "Fara internet — trec in modul offline")
            _online.value = ok
        }
    }

    private fun probe(host: String): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, 443), 3000) }
        true
    } catch (_: Exception) {
        false
    }
}
