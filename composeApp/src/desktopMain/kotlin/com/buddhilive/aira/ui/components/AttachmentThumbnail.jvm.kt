package com.buddhilive.aira.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

@Composable
actual fun rememberLocalImageBitmap(path: String): ImageBitmap? {
    var bitmap by remember(path) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(path) {
        if (path.isBlank()) {
            bitmap = null
            return@LaunchedEffect
        }
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(path)
                if (!file.exists() || !file.isFile) return@runCatching null
                val src: BufferedImage = ImageIO.read(file) ?: return@runCatching null
                val maxDim = 256
                val scale = minOf(1.0, maxDim.toDouble() / maxOf(src.width, src.height).coerceAtLeast(1))
                val targetW = (src.width * scale).toInt().coerceAtLeast(1)
                val targetH = (src.height * scale).toInt().coerceAtLeast(1)
                val scaled = if (scale < 1.0) {
                    val dst = BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB)
                    val g = dst.createGraphics()
                    g.drawImage(src, 0, 0, targetW, targetH, null)
                    g.dispose()
                    dst
                } else {
                    src
                }
                scaled.toComposeImageBitmap()
            }.getOrNull()
        }
    }

    return bitmap
}
