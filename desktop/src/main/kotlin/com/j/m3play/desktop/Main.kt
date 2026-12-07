package com.j.m3play.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "M3Play") {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Text("M3Play Desktop")
        }
    }
}
