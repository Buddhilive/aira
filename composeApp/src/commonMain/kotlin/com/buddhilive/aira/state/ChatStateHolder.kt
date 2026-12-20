package com.buddhilive.aira.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.buddhilive.aira.currentTimeMillis
import com.buddhilive.aira.data.AiraStore
import com.buddhilive.aira.data.MockData
import com.buddhilive.aira.deleteInstalledModel
import com.buddhilive.aira.deletePartialModelFiles
import com.buddhilive.aira.downloadModelFile
import com.buddhilive.aira.inspectLocalModel
import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.HfTokenValidationStatus
import com.buddhilive.aira.model.MEDGEMMA_MODEL_REPO
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.ModelDownloadError
import com.buddhilive.aira.model.ModelDownloadErrorKind
import com.buddhilive.aira.model.ModelDownloadResult
import com.buddhilive.aira.model.ModelDownloadStatus
import com.buddhilive.aira.model.ModelFileMetadata
import com.buddhilive.aira.model.PersistedAppState
import com.buddhilive.aira.model.ThemeMode
import com.buddhilive.aira.model.TokenValidationResult
import com.buddhilive.aira.pickAttachments
import com.buddhilive.aira.validateHfTokenAndRepo
import kotlinx.coroutines.CancellationException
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

    var bytesDownloaded by mutableLongStateOf(0L)
        private set

    var totalDownloadBytes by mutableLongStateOf(0L)
        private set

    var downloadSpeedBps by mutableDoubleStateOf(0.0)
        private set

    var downloadEtaSeconds by mutableStateOf<Long?>(null)
        private set

    var modelDownloadError by mutableStateOf<ModelDownloadError?>(null)
        private set

    var modelsDirPath by mutableStateOf("")
        private set

    var installedModelFilename by mutableStateOf<String?>(null)
        private set

    var installedModelSizeBytes by mutableLongStateOf(0L)
        private set

    var partialModelSizeBytes by mutableLongStateOf(0L)
        private set

    var tokenValidationStatus by mutableStateOf(HfTokenValidationStatus.IDLE)
        private set

    var tokenValidationMessage by mutableStateOf<String?>(null)
        private set

    var verifiedHfUsername by mutableStateOf<String?>(null)
        private set

    var discoveredModelMetadata by mutableStateOf<ModelFileMetadata?>(null)
        private set

    private var streamingJob: Job? = null
    private var validationJob: Job? = null
    private var downloadJob: Job? = null
    private var nextIdCounter = 1L

    val activeConversation: Conversation?
        get() = conversations.firstOrNull { it.id == activeConversationId }

    val sortedConversations: List<Conversation>
        get() = conversations.sortedByDescending { it.updatedAtMs }

    val isStreaming: Boolean
        get() = streamingMessageId != null

    val isModelReady: Boolean
        get() = modelDownloadStatus == ModelDownloadStatus.READY && installedModelFilename != null

    val isDownloadActive: Boolean
        get() = modelDownloadStatus == ModelDownloadStatus.DOWNLOADING ||
            modelDownloadStatus == ModelDownloadStatus.CHECKING

    init {
        val loaded = AiraStore.load()
        if (loaded != null) {
            conversations = loaded.conversations
            settings = loaded.settings
            sidebarCollapsed = loaded.sidebarCollapsed
            activeConversationId = loaded.conversations.maxByOrNull { it.updatedAtMs }?.id
        } else {
            val samples = MockData.initialConversations()
            conversations = samples
            activeConversationId = samples.firstOrNull()?.id
            persist()
        }
        refreshLocalModelState()
    }

    fun refreshLocalModelState() {
        val local = inspectLocalModel()
        modelsDirPath = local.modelsDir
        if (local.installedFile != null) {
            installedModelFilename = local.installedFile
            installedModelSizeBytes = local.installedSizeBytes
            partialModelSizeBytes = 0L
            modelDownloadStatus = ModelDownloadStatus.READY
            modelDownloadProgress = 1f
            bytesDownloaded = local.installedSizeBytes
            totalDownloadBytes = local.installedSizeBytes
            modelDownloadError = null
            if (!settings.medGemmaDownloaded) {
                settings = settings.copy(medGemmaDownloaded = true)
                persist()
            }
        } else {
            installedModelFilename = null
            installedModelSizeBytes = 0L
            partialModelSizeBytes = local.partialSizeBytes
            if (!isDownloadActive) {
                modelDownloadStatus = if (local.partialSizeBytes > 0L) {
                    ModelDownloadStatus.PAUSED
                } else {
                    ModelDownloadStatus.IDLE
                }
                bytesDownloaded = local.partialSizeBytes
                totalDownloadBytes = discoveredModelMetadata?.sizeBytes ?: 0L
                modelDownloadProgress = if (totalDownloadBytes > 0L && bytesDownloaded > 0L) {
                    (bytesDownloaded.toDouble() / totalDownloadBytes.toDouble()).toFloat().coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
            if (settings.medGemmaDownloaded) {
                settings = settings.copy(medGemmaDownloaded = false)
                persist()
            }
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
        if (!isModelReady) return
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
        if (!isModelReady) return
        inputText = prompt
        sendCurrentMessage()
    }

    fun sendCurrentMessage() {
        if (!isModelReady || isStreaming) return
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
        if (!isModelReady || isStreaming) return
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
        if (isDownloadActive) return
        val cleaned = token.trim()
        if (cleaned == settings.hfToken) return
        settings = settings.copy(hfToken = cleaned)
        tokenValidationStatus = HfTokenValidationStatus.IDLE
        tokenValidationMessage = null
        verifiedHfUsername = null
        if (modelDownloadStatus == ModelDownloadStatus.ERROR) {
            modelDownloadError = null
            modelDownloadStatus = if (partialModelSizeBytes > 0L) {
                ModelDownloadStatus.PAUSED
            } else {
                ModelDownloadStatus.IDLE
            }
        }
        persist()
    }

    fun verifyHfToken() {
        val token = settings.hfToken.trim()
        if (token.isEmpty() || isDownloadActive) return
        validationJob?.cancel()
        tokenValidationStatus = HfTokenValidationStatus.VALIDATING
        tokenValidationMessage = "Verifying token and model access…"
        verifiedHfUsername = null

        validationJob = scope.launch {
            val result = validateHfTokenAndRepo(token, MEDGEMMA_MODEL_REPO)
            applyValidationResult(result)
        }
    }

    private fun applyValidationResult(result: TokenValidationResult) {
        when (result) {
            is TokenValidationResult.Valid -> {
                tokenValidationStatus = HfTokenValidationStatus.VALID
                verifiedHfUsername = result.username
                discoveredModelMetadata = result.model
                tokenValidationMessage = "Verified as ${result.username} · Access granted"
                if (!isModelReady && result.model.sizeBytes > 0L) {
                    totalDownloadBytes = result.model.sizeBytes
                    if (bytesDownloaded > 0L) {
                        modelDownloadProgress = (bytesDownloaded.toDouble() / result.model.sizeBytes.toDouble())
                            .toFloat().coerceIn(0f, 1f)
                    }
                }
            }
            is TokenValidationResult.InvalidToken -> {
                tokenValidationStatus = HfTokenValidationStatus.INVALID
                verifiedHfUsername = null
                tokenValidationMessage = result.message
            }
            is TokenValidationResult.GatedAccessDenied -> {
                tokenValidationStatus = HfTokenValidationStatus.GATED_ACCESS_DENIED
                verifiedHfUsername = result.username
                tokenValidationMessage = result.message
            }
            is TokenValidationResult.NetworkError -> {
                tokenValidationStatus = HfTokenValidationStatus.ERROR
                tokenValidationMessage = result.message
            }
        }
    }

    fun startModelDownload() {
        val token = settings.hfToken.trim()
        if (token.isEmpty() || isDownloadActive || isModelReady) return

        validationJob?.cancel()
        downloadJob?.cancel()
        modelDownloadError = null
        downloadSpeedBps = 0.0
        downloadEtaSeconds = null
        modelDownloadStatus = ModelDownloadStatus.CHECKING

        downloadJob = scope.launch {
            try {
                // Always verify token + discover model file & size before starting download
                tokenValidationStatus = HfTokenValidationStatus.VALIDATING
                tokenValidationMessage = "Checking token and model access…"

                val validation = validateHfTokenAndRepo(token, MEDGEMMA_MODEL_REPO)
                applyValidationResult(validation)

                val meta = when (validation) {
                    is TokenValidationResult.Valid -> validation.model
                    is TokenValidationResult.InvalidToken -> {
                        modelDownloadError = ModelDownloadError(
                            kind = ModelDownloadErrorKind.INVALID_TOKEN,
                            message = validation.message,
                            httpStatus = 401,
                        )
                        modelDownloadStatus = ModelDownloadStatus.ERROR
                        return@launch
                    }
                    is TokenValidationResult.GatedAccessDenied -> {
                        modelDownloadError = ModelDownloadError(
                            kind = ModelDownloadErrorKind.GATED_ACCESS_DENIED,
                            message = validation.message,
                            httpStatus = 403,
                        )
                        modelDownloadStatus = ModelDownloadStatus.ERROR
                        return@launch
                    }
                    is TokenValidationResult.NetworkError -> {
                        modelDownloadError = ModelDownloadError(
                            kind = ModelDownloadErrorKind.NETWORK,
                            message = validation.message,
                            httpStatus = validation.httpStatus,
                        )
                        modelDownloadStatus = ModelDownloadStatus.ERROR
                        return@launch
                    }
                }

                modelDownloadStatus = ModelDownloadStatus.DOWNLOADING
                totalDownloadBytes = meta.sizeBytes

                val result = downloadModelFile(
                    token = token,
                    repo = MEDGEMMA_MODEL_REPO,
                    filename = meta.filename,
                    expectedSizeBytes = meta.sizeBytes,
                    onProgress = { snapshot ->
                        scope.launch {
                            if (modelDownloadStatus == ModelDownloadStatus.DOWNLOADING) {
                                bytesDownloaded = snapshot.bytesDownloaded
                                if (snapshot.totalBytes > 0L) {
                                    totalDownloadBytes = snapshot.totalBytes
                                }
                                modelDownloadProgress = snapshot.fraction
                                downloadSpeedBps = snapshot.bytesPerSecond
                                downloadEtaSeconds = snapshot.etaSeconds
                                partialModelSizeBytes = snapshot.bytesDownloaded
                            }
                        }
                    },
                )

                when (result) {
                    is ModelDownloadResult.Success -> {
                        installedModelFilename = result.filename
                        installedModelSizeBytes = result.sizeBytes
                        partialModelSizeBytes = 0L
                        bytesDownloaded = result.sizeBytes
                        totalDownloadBytes = result.sizeBytes
                        modelDownloadProgress = 1f
                        downloadSpeedBps = 0.0
                        downloadEtaSeconds = 0L
                        modelDownloadError = null
                        modelDownloadStatus = ModelDownloadStatus.READY
                        settings = settings.copy(medGemmaDownloaded = true)
                        persist()
                    }
                    is ModelDownloadResult.Failure -> {
                        modelDownloadError = result.error
                        modelDownloadStatus = ModelDownloadStatus.ERROR
                        downloadSpeedBps = 0.0
                        downloadEtaSeconds = null
                        when (result.error.kind) {
                            ModelDownloadErrorKind.INVALID_TOKEN -> {
                                tokenValidationStatus = HfTokenValidationStatus.INVALID
                                tokenValidationMessage = result.error.message
                            }
                            ModelDownloadErrorKind.GATED_ACCESS_DENIED -> {
                                tokenValidationStatus = HfTokenValidationStatus.GATED_ACCESS_DENIED
                                tokenValidationMessage = result.error.message
                            }
                            else -> Unit
                        }
                        val local = inspectLocalModel()
                        partialModelSizeBytes = local.partialSizeBytes
                        bytesDownloaded = local.partialSizeBytes
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                modelDownloadError = ModelDownloadError(
                    kind = ModelDownloadErrorKind.UNKNOWN,
                    message = e.message ?: "Unexpected download error.",
                )
                modelDownloadStatus = ModelDownloadStatus.ERROR
            }
        }
    }

    fun cancelModelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        deletePartialModelFiles()
        partialModelSizeBytes = 0L
        bytesDownloaded = 0L
        modelDownloadProgress = 0f
        downloadSpeedBps = 0.0
        downloadEtaSeconds = null
        modelDownloadError = null
        modelDownloadStatus = ModelDownloadStatus.IDLE
    }

    fun removeModel() {
        downloadJob?.cancel()
        downloadJob = null
        val filename = installedModelFilename
        if (filename != null) {
            deleteInstalledModel(filename)
        }
        deletePartialModelFiles()
        installedModelFilename = null
        installedModelSizeBytes = 0L
        partialModelSizeBytes = 0L
        bytesDownloaded = 0L
        totalDownloadBytes = discoveredModelMetadata?.sizeBytes ?: 0L
        modelDownloadProgress = 0f
        downloadSpeedBps = 0.0
        downloadEtaSeconds = null
        modelDownloadError = null
        modelDownloadStatus = ModelDownloadStatus.IDLE
        settings = settings.copy(medGemmaDownloaded = false)
        persist()
    }
}
