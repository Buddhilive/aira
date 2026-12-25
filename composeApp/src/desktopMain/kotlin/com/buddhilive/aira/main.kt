package com.buddhilive.aira

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import aira.composeapp.generated.resources.Res
import aira.composeapp.generated.resources.app_icon
import com.buddhilive.aira.state.ChatStateHolder
import org.jetbrains.compose.resources.painterResource
import java.awt.Dimension

fun main() = application {
    val scope = rememberCoroutineScope()
    val state = remember { ChatStateHolder(scope) }
    var showExitDownloadDialog by remember { mutableStateOf(false) }

    val windowState = rememberWindowState(
        width = 1024.dp,
        height = 720.dp,
    )

    Window(
        onCloseRequest = {
            if (state.isDownloadActive) {
                showExitDownloadDialog = true
            } else {
                state.dispose()
                exitApplication()
            }
        },
        title = "AIRA",
        icon = painterResource(Res.drawable.app_icon),
        state = windowState,
    ) {
        window.minimumSize = Dimension(640, 480)
        App(
            stateHolder = state,
            showExitDownloadDialog = showExitDownloadDialog,
            onDismissExitDialog = { showExitDownloadDialog = false },
            onConfirmExit = {
                showExitDownloadDialog = false
                state.dispose()
                exitApplication()
            },
        )
    }
}
