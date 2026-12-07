package com.j.m3play.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.j.m3play.desktop.core.APP_VERSION
import com.j.m3play.desktop.core.AppPaths
import com.j.m3play.desktop.core.UpdateState
import com.j.m3play.desktop.core.Updater
import com.j.m3play.desktop.core.AudioQualitySetting
import com.j.m3play.desktop.core.DownloadFormat
import com.j.m3play.desktop.core.SettingsStore
import com.j.m3play.desktop.core.formatBytes
import com.j.m3play.desktop.library.MediaLibrary
import kotlinx.coroutines.launch
import java.io.File
import javax.swing.JFileChooser


@Composable
fun SettingsScreen() {
    val s by SettingsStore.state.collectAsState()
    val entries by MediaLibrary.entries.collectAsState()
    val scope = rememberCoroutineScope()
    val cacheUsed = entries.values.filter { it.kind == com.j.m3play.desktop.library.EntryKind.CACHE }.sumOf { it.size }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Setări", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        Group("Cont YouTube Music") {
            AccountSettingsContent()
            val acc by com.j.m3play.desktop.account.Account.state.collectAsState()
            if (acc.loggedIn) {
                SwitchRow("Trimite melodiile ascultate în istoricul contului", "Apar în istoricul YouTube Music și îmbunătățesc recomandările.", s.syncHistory) { v ->
                    SettingsStore.update { it.copy(syncHistory = v) }
                }
            }
        }

        Group("Cache automat") {
            SwitchRow("Salvează automat melodiile ascultate", "Le poți asculta din nou și fără internet.", s.cacheEnabled) { v ->
                SettingsStore.update { it.copy(cacheEnabled = v) }
            }
            if (s.cacheEnabled) {
                Text("Limită de spațiu", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 4, 8, 16, 0).forEach { gb ->
                        FilterChip(
                            selected = s.cacheLimitGb == gb,
                            onClick = { SettingsStore.update { it.copy(cacheLimitGb = gb) }; MediaLibrary.enforceCacheLimit() },
                            label = { Text(if (gb == 0) "Nelimitat" else "$gb GB") },
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ocupat acum: ${formatBytes(cacheUsed)}", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { MediaLibrary.clearCache() }) { Text("Golește cache-ul") }
            }
        }

        Group("Descărcări") {
            Text("Folderul pentru muzica descărcată", style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.downloadDir, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = {
                    val chooser = JFileChooser(File(s.downloadDir)).apply {
                        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        dialogTitle = "Alege folderul pentru muzică"
                    }
                    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        val dir = chooser.selectedFile.absolutePath
                        SettingsStore.update { it.copy(downloadDir = dir) }
                        scope.launch { MediaLibrary.scanDownloadDir() }
                    }
                }) { Text("Schimbă…") }
                TextButton(onClick = { openFolder(File(s.downloadDir)) }) { Icon(Icons.Default.FolderOpen, null) }
            }
            Text("Format", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = s.downloadFormat == DownloadFormat.M4A, onClick = { SettingsStore.update { it.copy(downloadFormat = DownloadFormat.M4A) } }, label = { Text("M4A (AAC) — merge peste tot") })
                FilterChip(selected = false, onClick = {}, enabled = false, label = { Text("Opus — în curând") })
            }
            Text(
                "Fișierele sunt salvate ca Artist / Album / Titlu.m4a, cu titlu, artist, album și copertă incluse.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SwitchRow("Scanează folderul la pornire", "Fișierele audio puse manual acolo apar în bibliotecă.", s.scanDownloadDir) { v ->
                SettingsStore.update { it.copy(scanDownloadDir = v) }
            }
        }

        Group("Redare") {
            Text("Calitate audio", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    AudioQualitySetting.AUTO to "Automat",
                    AudioQualitySetting.HIGHEST to "Maximă",
                    AudioQualitySetting.HIGH to "Ridicată",
                    AudioQualitySetting.LOW to "Redusă",
                ).forEach { (q, label) ->
                    FilterChip(selected = s.audioQuality == q, onClick = { SettingsStore.update { it.copy(audioQuality = q) } }, label = { Text(label) })
                }
            }
            SwitchRow("Radio automat", "Când pornești o melodie, coada se umple cu melodii asemănătoare.", s.autoRadio) { v ->
                SettingsStore.update { it.copy(autoRadio = v) }
            }
            if (AppPaths.os == com.j.m3play.desktop.core.OsType.WINDOWS) {
                SwitchRow("Tastele media de pe tastatură", "Play/Pauză, Următoarea, Anterioara (necesită repornire).", s.mediaKeys) { v ->
                    SettingsStore.update { it.copy(mediaKeys = v) }
                }
            }
        }

        Group("Aspect") {
            SwitchRow("Culori din copertă", "Tema se adaptează după coperta melodiei care rulează.", s.dynamicColors) { v ->
                SettingsStore.update { it.copy(dynamicColors = v) }
            }
            SwitchRow("Negru pur", "Fundal complet negru (arată bine pe ecrane OLED).", s.pureBlack) { v ->
                SettingsStore.update { it.copy(pureBlack = v) }
            }
        }

        Group("Actualizări") {
            val update by Updater.state.collectAsState()
            SwitchRow("Verifică automat la pornire", "Te anunță când apare o versiune nouă pe GitHub.", s.autoCheckUpdates) { v ->
                SettingsStore.update { it.copy(autoCheckUpdates = v) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    when (val u = update) {
                        UpdateState.Idle -> "Versiunea instalată: $APP_VERSION"
                        UpdateState.Checking -> "Verific…"
                        UpdateState.UpToDate -> "Ai cea mai nouă versiune ($APP_VERSION)."
                        is UpdateState.Available -> "Versiunea ${u.release.version} e disponibilă."
                        is UpdateState.Downloading -> "Descarc ${u.release.version}… ${(u.progress * 100).toInt()}%"
                        is UpdateState.Ready, is UpdateState.Installing -> "Se instalează…"
                        is UpdateState.ManualInstall -> "Instalează manual: ${u.command}"
                        is UpdateState.Error -> "Eroare: ${u.message}"
                    },
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val u = update
                if (u is UpdateState.Available) {
                    OutlinedButton(onClick = { Updater.downloadAndInstall(u.release) }) {
                        Text(if (Updater.canAutoInstall) "Actualizează" else "Descarcă")
                    }
                } else {
                    OutlinedButton(
                        onClick = { scope.launch { Updater.check(manual = true) } },
                        enabled = u !is UpdateState.Checking && u !is UpdateState.Downloading && u !is UpdateState.Installing,
                    ) { Text("Verifică acum") }
                }
            }
        }

        Group("Despre") {
            Text("M3Play Desktop $APP_VERSION", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Port pentru PC al aplicației M3 Play (JAY01-CYBER), bazată pe ArchiveTune. Licență GPL-3.0.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { openFolder(AppPaths.dataDir) }) { Text("Deschide folderul cu date și jurnal") }
            }
        }
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().widthIn(max = 900.dp),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            content()
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
