package com.buddhilive.aira

import com.buddhilive.aira.model.AttachedFile
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import java.util.UUID

private class JvmPlatform : Platform {
    override val name: String = System.getProperty("os.name") ?: "Unknown OS"
    override val osVersion: String = System.getProperty("os.version") ?: "Unknown"
    override val architecture: String = System.getProperty("os.arch") ?: "Unknown"
    override val runtimeVersion: String = System.getProperty("java.version") ?: "Unknown"
}

actual fun getPlatform(): Platform = JvmPlatform()

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun pickAttachments(): List<AttachedFile> {
    val dialog = FileDialog(null as Frame?, "Attach Research Files", FileDialog.LOAD).apply {
        isMultipleMode = true
        isVisible = true
    }
    val files = dialog.files ?: return emptyList()
    return files.mapNotNull { file ->
        if (file.name.isNullOrBlank()) null
        else AttachedFile(
            id = UUID.randomUUID().toString(),
            name = file.name,
            sizeBytes = if (file.exists()) file.length() else 0L,
        )
    }
}

private fun stateFile(): File {
    val home = System.getProperty("user.home") ?: "."
    val dir = File(home, ".aira")
    if (!dir.exists()) {
        dir.mkdirs()
    }
    return File(dir, "state.json")
}

actual fun readPersistedStateJson(): String? {
    return runCatching {
        val file = stateFile()
        if (file.exists() && file.isFile) file.readText(Charsets.UTF_8) else null
    }.getOrNull()
}

actual fun writePersistedStateJson(json: String) {
    runCatching {
        val file = stateFile()
        file.writeText(json, Charsets.UTF_8)
    }
}

actual fun openExternalUrl(url: String) {
    runCatching {
        if (Desktop.isDesktopSupported()) {
            val desktop = Desktop.getDesktop()
            if (desktop.isSupported(Desktop.Action.BROWSE)) {
                desktop.browse(URI(url))
            }
        }
    }
}
