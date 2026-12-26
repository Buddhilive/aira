package com.buddhilive.aira.ui.components

import aira.composeapp.generated.resources.Res
import aira.composeapp.generated.resources.aira_logo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.buddhilive.aira.data.MockData
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.EngineStatus
import com.buddhilive.aira.model.InferenceBackend
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.ModelDownloadStatus
import com.buddhilive.aira.model.PromptSuggestion
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

@Composable
fun ChatTopBar(
    title: String,
    downloadStatus: ModelDownloadStatus,
    downloadProgress: Float,
    engineStatus: EngineStatus,
    activeBackend: InferenceBackend?,
    usedCpuFallback: Boolean,
    showDownloadPill: Boolean,
    onOpenSettings: () -> Unit,
    ambientPillText: String? = null,
    onClickAmbientPill: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val isModelReady = downloadStatus == ModelDownloadStatus.READY
    val isDownloading = downloadStatus == ModelDownloadStatus.DOWNLOADING ||
        downloadStatus == ModelDownloadStatus.CHECKING

    val badgeText = when {
        isModelReady && engineStatus == EngineStatus.LOADING -> "Loading engine…"
        isModelReady && engineStatus == EngineStatus.READY -> {
            val backendLabel = when {
                usedCpuFallback -> "CPU fallback"
                activeBackend != null -> activeBackend.label
                else -> "Ready"
            }
            "MedGemma · $backendLabel"
        }
        isModelReady && engineStatus == EngineStatus.ERROR -> "Engine Error"
        isModelReady -> "MedGemma Ready"
        downloadStatus == ModelDownloadStatus.CHECKING -> "Verifying model…"
        downloadStatus == ModelDownloadStatus.DOWNLOADING && showDownloadPill ->
            "Downloading ${(downloadProgress * 100).toInt().coerceIn(0, 100)}%"
        downloadStatus == ModelDownloadStatus.DOWNLOADING -> "Downloading…"
        downloadStatus == ModelDownloadStatus.PAUSED -> "Download Paused"
        else -> "Model Not Installed"
    }

    val dotColor = when {
        isModelReady && engineStatus == EngineStatus.READY -> MaterialTheme.colorScheme.primary
        isModelReady && engineStatus == EngineStatus.LOADING -> MaterialTheme.colorScheme.tertiary
        isModelReady && engineStatus == EngineStatus.ERROR -> MaterialTheme.colorScheme.error
        isModelReady -> MaterialTheme.colorScheme.primary
        isDownloading -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!ambientPillText.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onClickAmbientPill),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                            Text(
                                text = ambientPillText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isDownloading && showDownloadPill) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onOpenSettings),
                ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isDownloading && showDownloadPill) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isDownloading && showDownloadPill) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
fun ModelRequiredBanner(
    downloadStatus: ModelDownloadStatus,
    downloadProgress: Float,
    partialBytesLabel: String?,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDownloading = downloadStatus == ModelDownloadStatus.DOWNLOADING
    val isChecking = downloadStatus == ModelDownloadStatus.CHECKING
    val percent = (downloadProgress * 100).toInt().coerceIn(0, 100)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (isDownloading || isChecking) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                ) {
                    Icon(
                        imageVector = if (isDownloading || isChecking) {
                            Icons.Outlined.Download
                        } else {
                            Icons.Outlined.WarningAmber
                        },
                        contentDescription = null,
                        tint = if (isDownloading || isChecking) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        modifier = Modifier.size(18.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = when {
                                isDownloading -> "Downloading MedGemma model ($percent%)…"
                                isChecking -> "Verifying Hugging Face token and model access…"
                                downloadStatus == ModelDownloadStatus.PAUSED ->
                                    "Model download paused${if (partialBytesLabel != null) " ($partialBytesLabel saved)" else ""}."
                                else -> "MedGemma model is not installed."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = when {
                                isDownloading || isChecking -> "Chat will unlock automatically once installation completes."
                                else -> "Open Settings to configure HF_TOKEN and download the local model before chatting."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                OutlinedButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.widthIn(min = 6.dp))
                    Text(if (isDownloading || isChecking) "View Progress" else "Open Settings")
                }
            }
            if (isDownloading) {
                LinearProgressIndicator(
                    progress = { downloadProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                )
            } else if (isChecking) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
fun ChatMessageArea(
    conversationId: String?,
    messages: List<ChatMessage>,
    streamingMessageId: String?,
    isSearchingPubMed: Boolean = false,
    isModelReady: Boolean,
    compactionCutoffMessageId: String? = null,
    onSelectPrompt: (String) -> Unit,
    onRegenerate: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (messages.isEmpty()) {
        EmptyChatState(
            suggestions = MockData.promptSuggestions,
            enabled = isModelReady,
            onSelectPrompt = onSelectPrompt,
            modifier = modifier,
        )
        return
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val isNearBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            lastVisible.index >= layoutInfo.totalItemsCount - 1 &&
                lastVisible.offset + lastVisible.size <= layoutInfo.viewportEndOffset + 120
        }
    }

    // Scroll to bottom when switching conversations
    LaunchedEffect(conversationId) {
        if (messages.isNotEmpty()) {
            listState.scrollToItem(messages.lastIndex)
        }
    }

    // Auto-scroll on new messages / streaming updates only when user is already near bottom
    val lastContentLength = messages.lastOrNull()?.let { it.content.length + it.reasoning.length } ?: 0
    LaunchedEffect(messages.size, lastContentLength) {
        if (messages.isNotEmpty() && isNearBottom) {
            listState.scrollToItem(messages.lastIndex, scrollOffset = Int.MAX_VALUE / 2)
        }
    }

    val latestAssistantIndex = remember(messages) {
        messages.indexOfLast { it.role == MessageRole.ASSISTANT }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            itemsIndexed(
                items = messages,
                key = { _, msg -> msg.id },
            ) { index, message ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(modifier = Modifier.fillMaxWidth().widthIn(max = 820.dp)) {
                        when (message.role) {
                            MessageRole.USER -> UserMessageBubble(message = message)
                            MessageRole.ASSISTANT -> AssistantMessageRow(
                                message = message,
                                isStreaming = message.id == streamingMessageId,
                                isSearchingPubMed = isSearchingPubMed && message.id == streamingMessageId,
                                showRegenerate = isModelReady && index == latestAssistantIndex && streamingMessageId == null,
                                onRegenerate = onRegenerate,
                                onOpenSettings = onOpenSettings,
                            )
                        }
                    }
                    if (compactionCutoffMessageId != null && message.id == compactionCutoffMessageId) {
                        ContextCompactedDivider(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 820.dp)
                                .padding(top = 20.dp),
                        )
                    }
                }
            }
        }

        // Floating Scroll to bottom button
        AnimatedVisibility(
            visible = !isNearBottom,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp),
        ) {
            SmallFloatingActionButton(
                onClick = {
                    scope.launch {
                        if (messages.isNotEmpty()) {
                            listState.animateScrollToItem(messages.lastIndex)
                        }
                    }
                },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant,
                    CircleShape,
                ),
            ) {
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = "Scroll to bottom",
                )
            }
        }
    }
}

@Composable
private fun ContextCompactedDivider(
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Compress,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "Context compacted",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
        )
    }
}

@Composable
private fun EmptyChatState(
    suggestions: List<PromptSuggestion>,
    enabled: Boolean,
    onSelectPrompt: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(Res.drawable.aira_logo),
            contentDescription = "AIRA logo",
            modifier = Modifier.size(56.dp),
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "How can AIRA assist your research?",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Ask clinical questions, verify with PubMed, or attach medical images and audio.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(28.dp))

        Column(
            modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            suggestions.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowItems.forEach { suggestion ->
                        SuggestionCard(
                            suggestion = suggestion,
                            enabled = enabled,
                            onClick = { onSelectPrompt(suggestion.prompt) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionCard(
    suggestion: PromptSuggestion,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.55f)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = suggestion.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = suggestion.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
