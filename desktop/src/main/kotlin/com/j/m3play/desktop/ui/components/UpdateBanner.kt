package com.j.m3play.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.j.m3play.desktop.core.APP_VERSION
import com.j.m3play.desktop.core.ReleaseInfo
import com.j.m3play.desktop.core.UpdateState
import com.j.m3play.desktop.core.Updater

/** Banner discret care anunta o versiune noua. */
@Composable
fun UpdateBanner(modifier: Modifier = Modifier) {
    val state by Updater.state.collectAsState()
    val dismissed by Updater.dismissed.collectAsState()
    var notesFor by remember { mutableStateOf<ReleaseInfo?>(null) }

    val release = when (val s = state) {
        is UpdateState.Available -> s.release
        is UpdateState.Downloading -> s.release
        is UpdateState.Ready -> s.release
        is UpdateState.Installing -> s.release
        is UpdateState.ManualInstall -> s.release
        else -> null
    }
    if (release == null || (dismissed && state is UpdateState.Available)) return

    Surface(
        modifier = modifier.widthIn(max = 720.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.SystemUpdateAlt, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Column(Modifier.weight(1f)) {
                    Text(
                        when (val s = state) {
                            is UpdateState.Downloading -> "Descarc versiunea ${release.version}…"
                            is UpdateState.Ready, is UpdateState.Installing -> "Se instalează versiunea ${release.version}. Aplicația repornește singură."
                            is UpdateState.ManualInstall -> "Pachetul e descărcat. Instalează-l din terminal:"
                            else -> "Versiunea ${release.version} e disponibilă (ai $APP_VERSION)"
                        },
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val s = state
                    if (s is UpdateState.ManualInstall) {
                        SelectionContainer { Text(s.command, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                    }
                }
                if (state is UpdateState.Available) {
                    if (release.notes.isNotBlank()) TextButton(onClick = { notesFor = release }) { Text("Ce e nou") }
                    TextButton(onClick = { Updater.skip(release) }) { Text("Sari peste") }
                    TextButton(onClick = { Updater.dismissed.value = true }) { Text("Mai târziu") }
                    Button(onClick = { Updater.downloadAndInstall(release) }) {
                        Text(if (Updater.canAutoInstall) "Actualizează" else "Descarcă")
                    }
                }
            }
            val s = state
            if (s is UpdateState.Downloading) {
                LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    notesFor?.let { r ->
        AlertDialog(
            onDismissRequest = { notesFor = null },
            title = { Text("Noutăți în versiunea ${r.version}") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(r.notes.replace(Regex("""(?m)^#+\s*"""), "").replace("**", ""))
                }
            },
            confirmButton = {
                Button(onClick = { notesFor = null; Updater.downloadAndInstall(r) }) {
                    Text(if (Updater.canAutoInstall) "Actualizează" else "Descarcă")
                }
            },
            dismissButton = { TextButton(onClick = { notesFor = null }) { Text("Închide") } },
        )
    }
}
