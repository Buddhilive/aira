package com.buddhilive.aira

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension

fun main() = application {
    val windowState = rememberWindowState(
        width = 1024.dp,
        height = 720.dp,
    )

    Window(
        onCloseRequest = ::exitApplication,
        title = "AIRA",
        state = windowState,
    ) {
        window.minimumSize = Dimension(640, 480)
        App()
    }
}
