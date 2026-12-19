package com.buddhilive.aira

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.buddhilive.aira.model.ModelDownloadStatus
import com.buddhilive.aira.model.ThemeMode
import com.buddhilive.aira.state.ChatStateHolder
import com.buddhilive.aira.ui.components.ChatComposer
import com.buddhilive.aira.ui.components.ChatMessageArea
import com.buddhilive.aira.ui.components.ChatTopBar
import com.buddhilive.aira.ui.components.SettingsDialog
import com.buddhilive.aira.ui.components.Sidebar
import com.buddhilive.aira.ui.theme.AiraTheme

@Composable
fun App() {
    val scope = rememberCoroutineScope()
    val state = remember { ChatStateHolder(scope) }
    val platform = remember { getPlatform() }
    val systemDark = isSystemInDarkTheme()

    val darkTheme = when (state.settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    AiraTheme(darkTheme = darkTheme) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                Sidebar(
                    conversations = state.sortedConversations,
                    activeConversationId = state.activeConversationId,
                    collapsed = state.sidebarCollapsed,
                    onToggleCollapse = state::toggleSidebar,
                    onNewChat = state::startNewChat,
                    onSelectConversation = state::selectConversation,
                    onRenameConversation = state::renameConversation,
                    onDeleteConversation = state::deleteConversation,
                    onOpenSettings = state::openSettings,
                )

                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    val active = state.activeConversation
                    ChatTopBar(
                        title = active?.title ?: "New Chat",
                        isModelReady = state.modelDownloadStatus == ModelDownloadStatus.READY,
                    )

                    ChatMessageArea(
                        conversationId = active?.id,
                        messages = active?.messages.orEmpty(),
                        streamingMessageId = state.streamingMessageId,
                        onSelectPrompt = state::sendPromptText,
                        onRegenerate = state::regenerateLastResponse,
                        modifier = Modifier.weight(1f),
                    )

                    ChatComposer(
                        inputText = state.inputText,
                        attachments = state.pendingAttachments,
                        isStreaming = state.isStreaming,
                        onInputChange = state::updateInput,
                        onPickAttachments = state::attachFilesFromPicker,
                        onRemoveAttachment = state::removePendingAttachment,
                        onSend = state::sendCurrentMessage,
                        onStop = state::stopStreaming,
                    )
                }
            }

            if (state.showSettingsDialog) {
                SettingsDialog(
                    settings = state.settings,
                    downloadStatus = state.modelDownloadStatus,
                    downloadProgress = state.modelDownloadProgress,
                    platform = platform,
                    chatCount = state.conversations.size,
                    onDismiss = state::closeSettings,
                    onThemeModeChange = state::updateThemeMode,
                    onHfTokenChange = state::updateHfToken,
                    onStartModelDownload = state::startMockModelDownload,
                    onCancelModelDownload = state::cancelMockModelDownload,
                    onRemoveModel = state::removeMockModel,
                    onClearAllChats = state::clearAllChats,
                )
            }
        }
    }
}
