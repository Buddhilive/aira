package com.buddhilive.aira.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap

@Composable
expect fun rememberLocalImageBitmap(path: String): ImageBitmap?
