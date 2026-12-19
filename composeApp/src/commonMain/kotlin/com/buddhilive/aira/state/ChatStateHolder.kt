package com.buddhilive.aira.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.buddhilive.aira.currentTimeMillis
import com.buddhilive.aira.data.AiraStore
import com.buddhilive.aira.data.MockData
import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.ModelDownloadStatus
import com.buddhilive.aira.model.PersistedAppState
import com.buddhilive.aira.model.ThemeMode
import com.buddhilive.aira.pickAttachments
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ChatStateHolder(
    private val scope: CoroutineScope,
) {
    var conversations by mutableStateOf<List<Conversation>>(emptyList())
        private set

    var activeConversationId by mutableStateOf<String?>(null)
        private set

    var sidebarCollapsed by mutableStateOf(false)
        private set

    var settings by mutableStateOf(AppSettings())
        private set

    var showSettingsDialog by mutableStateOf(false)
        private set

    var inputText by mutableStateOf("")
        private set

    var pendingAttachments by mutableStateOf<List<AttachedFile>>(emptyList())
        private set

    var streamingMessageId by mutableStateOf<String?>(null)
        private set

    var modelDownloadStatus by mutableStateOf(ModelDownloadStatus.IDLE)
        private set

    var modelDownloadProgress by mutableFloatStateOf(0f)
        private set

    private var streamingJob: Job? = null
    private var downloadJob: Job? = null
    private var nextIdCounter = 1L

    val activeConversation: Conversation?
        get() = conversations.firstOrNull { it.id == activeConversationId }

    val sortedConversations: List<Conversation>
        get() = conversations.sortedByDescending { it.updatedAtMs }

    val isStreaming: Boolean
        get() = streamingMessageId != null

    init {
        val loaded = AiraStore.load()
        if (loaded != null) {
            conversations = loaded.conversations
            settings = loaded.settings
            sidebarCollapsed = loaded.sidebarCollapsed
            modelDownloadStatus = if (loaded.settings.medGemmaDownloaded) {
                ModelDownloadStatus.READY
            } else {
                ModelDownloadStatus.IDLE
            }
            activeConversationId = loaded.conversations.maxByOrNull { it.updatedAtMs }?.id
        } else {
            val samples = MockData.initialConversations()
            conversations = samples
            activeConversationId = samples.firstOrNull()?.id
            persist()
        }
    }

    private fun generateId(prefix: String): String {
        nextIdCounter++
        return "$prefix-${currentTimeMillis()}-$nextIdCounter"
    }

    private fun persist() {
        AiraStore.save(
            PersistedAppState(
                conversations = conversations,
                settings = settings,
                sidebarCollapsed = sidebarCollapsed,
            ),
        )
    }

    fun toggleSidebar() {
        sidebarCollapsed = !sidebarCollapsed
        persist()
    }

    fun openSettings() {
        showSettingsDialog = true
    }

    fun closeSettings() {
        showSettingsDialog = false
    }

    fun updateInput(text: String) {
        inputText = text
    }

    fun attachFilesFromPicker() {
        val picked = pickAttachments()
        if (picked.isNotEmpty()) {
            pendingAttachments = pendingAttachments + picked
        }
    }

    fun removePendingAttachment(id: String) {
        pendingAttachments = pendingAttachments.filterNot { it.id == id }
    }

    fun startNewChat() {
        stopStreaming()
        activeConversationId = null
        inputText = ""
        pendingAttachments = emptyList()
    }

    fun selectConversation(id: String) {
        if (activeConversationId == id) return
        stopStreaming()
        activeConversationId = id
        pendingAttachments = emptyList()
    }

    fun renameConversation(id: String, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        conversations = conversations.map { conv ->
            if (conv.id == id) conv.copy(title = cleaned) else conv
        }
        persist()
    }

    fun deleteConversation(id: String) {
        if (activeConversationId == id) {
            stopStreaming()
            activeConversationId = null
        }
        conversations = conversations.filterNot { it.id == id }
        persist()
    }

    fun clearAllChats() {
        stopStreaming()
        conversations = emptyList()
        activeConversationId = null
        persist()
    }

    fun sendPromptText(prompt: String) {
        inputText = prompt
        sendCurrentMessage()
    }

    fun sendCurrentMessage() {
        if (isStreaming) return
        val prompt = inputText.trim()
        val attachments = pendingAttachments
        if (prompt.isEmpty() && attachments.isEmpty()) return

        val now = currentTimeMillis()
        val userMessage = ChatMessage(
            id = generateId("msg"),
            role = MessageRole.USER,
            content = prompt,
            timestampMs = now,
            attachments = attachments,
        )

        val assistantId = generateId("msg")
        val assistantPlaceholder = ChatMessage(
            id = assistantId,
            role = MessageRole.ASSISTANT,
            content = "",
            timestampMs = now + 1,
        )

        val existing = activeConversation
        val targetConvId: String
        if (existing == null) {
            targetConvId = generateId("conv")
            val autoTitle = prompt.ifBlank {
                attachments.firstOrNull()?.name ?: "New Research Chat"
            }.take(42).let { if (prompt.length > 42) "$it…" else it }

            val newConv = Conversation(
                id = targetConvId,
                title = autoTitle,
                messages = listOf(userMessage, assistantPlaceholder),
                updatedAtMs = now,
            )
            conversations = listOf(newConv) + conversations
            activeConversationId = targetConvId
        } else {
            targetConvId = existing.id
            conversations = conversations.map { conv ->
                if (conv.id == targetConvId) {
                    conv.copy(
                        messages = conv.messages + userMessage + assistantPlaceholder,
                        updatedAtMs = now,
                    )
                } else {
                    conv
                }
            }
        }

        inputText = ""
        pendingAttachments = emptyList()
        persist()

        val fullReply = MockData.generateMockResponse(
            userPrompt = prompt.ifBlank { "Attached file analysis" },
            attachments = attachments,
        )
        streamAssistantReply(targetConvId, assistantId, fullReply)
    }

    fun regenerateLastResponse() {
        if (isStreaming) return
        val conv = activeConversation ?: return
        val lastUserIndex = conv.messages.indexOfLast { it.role == MessageRole.USER }
        if (lastUserIndex == -1) return

        val lastUserMsg = conv.messages[lastUserIndex]
        val assistantId = generateId("msg")
        val now = currentTimeMillis()
        val assistantPlaceholder = ChatMessage(
            id = assistantId,
            role = MessageRole.ASSISTANT,
            content = "",
            timestampMs = now,
        )

        conversations = conversations.map { c ->
            if (c.id == conv.id) {
                c.copy(
                    messages = c.messages.take(lastUserIndex + 1) + assistantPlaceholder,
                    updatedAtMs = now,
                )
            } else {
                c
            }
        }
        persist()

        val fullReply = MockData.generateMockResponse(
            userPrompt = lastUserMsg.content.ifBlank { "Attached file analysis" },
            attachments = lastUserMsg.attachments,
        )
        streamAssistantReply(conv.id, assistantId, fullReply)
    }

    private fun streamAssistantReply(
        conversationId: String,
        messageId: String,
        fullText: String,
    ) {
        streamingJob?.cancel()
        streamingMessageId = messageId

        streamingJob = scope.launch {
            try {
                // Brief initial thinking delay
                delay(220)
                val chunkSize = 18
                var cursor = 0
                while (cursor < fullText.length) {
                    val end = (cursor + chunkSize).coerceAtMost(fullText.length)
                    cursor = end
                    val partial = fullText.substring(0, end)
                    updateMessageContent(conversationId, messageId, partial)
                    delay(28)
                }
            } finally {
                streamingMessageId = null
                persist()
            }
        }
    }

    private fun updateMessageContent(
        conversationId: String,
        messageId: String,
        content: String,
    ) {
        conversations = conversations.map { conv ->
            if (conv.id == conversationId) {
                conv.copy(
                    messages = conv.messages.map { msg ->
                        if (msg.id == messageId) msg.copy(content = content) else msg
                    },
                )
            } else {
                conv
            }
        }
    }

    fun stopStreaming() {
        streamingJob?.cancel()
        streamingJob = null
        streamingMessageId = null
        persist()
    }

    fun updateThemeMode(mode: ThemeMode) {
        settings = settings.copy(themeMode = mode)
        persist()
    }

    fun updateHfToken(token: String) {
        settings = settings.copy(hfToken = token.trim())
        persist()
    }

    fun startMockModelDownload() {
        if (settings.hfToken.isBlank() || modelDownloadStatus == ModelDownloadStatus.DOWNLOADING) return
        modelDownloadStatus = ModelDownloadStatus.DOWNLOADING
        modelDownloadProgress = 0f

        downloadJob?.cancel()
        downloadJob = scope.launch {
            var p = 0f
            while (p < 1f) {
                delay(120)
                p = (p + 0.045f).coerceAtMost(1f)
                modelDownloadProgress = p
            }
            modelDownloadStatus = ModelDownloadStatus.READY
            settings = settings.copy(medGemmaDownloaded = true)
            persist()
        }
    }

    fun cancelMockModelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        modelDownloadProgress = 0f
        modelDownloadStatus = ModelDownloadStatus.IDLE
    }

    fun removeMockModel() {
        downloadJob?.cancel()
        downloadJob = null
        modelDownloadProgress = 0f
        modelDownloadStatus = ModelDownloadStatus.IDLE
        settings = settings.copy(medGemmaDownloaded = false)
        persist()
    }
}
