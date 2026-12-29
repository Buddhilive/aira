package com.buddhilive.aira.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.buddhilive.aira.analyzeSystemHardware
import com.buddhilive.aira.cancelActiveCompaction
import com.buddhilive.aira.cancelActiveInference
import com.buddhilive.aira.cancelActivePubMedQuery
import com.buddhilive.aira.closeInferenceEngine
import com.buddhilive.aira.copyAttachmentsToConversation
import com.buddhilive.aira.currentTimeMillis
import com.buddhilive.aira.data.AiraStore
import com.buddhilive.aira.deleteInstalledModel
import com.buddhilive.aira.deletePartialModelFiles
import com.buddhilive.aira.downloadModelFile
import com.buddhilive.aira.generatePubMedQuery
import com.buddhilive.aira.getInstalledModelPath
import com.buddhilive.aira.getPatient
import com.buddhilive.aira.initializeInferenceEngine
import com.buddhilive.aira.inspectLocalModel
import com.buddhilive.aira.listAmbientNotesForPatient
import com.buddhilive.aira.listMedicalRecords
import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.COMPACTION_CHUNK_BUDGET_RATIO
import com.buddhilive.aira.model.COMPACTION_SYSTEM_PROMPT
import com.buddhilive.aira.model.COMPACTION_TRIGGER_THRESHOLD
import com.buddhilive.aira.model.ChatError
import com.buddhilive.aira.model.ChatErrorKind
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.CompactionError
import com.buddhilive.aira.model.ContextCompactionState
import com.buddhilive.aira.model.ContextLengthOption
import com.buddhilive.aira.model.ContextUsageSnapshot
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.EngineStatus
import com.buddhilive.aira.model.GenerationRequest
import com.buddhilive.aira.model.HfTokenValidationStatus
import com.buddhilive.aira.model.InferenceBackend
import com.buddhilive.aira.model.InferenceConfigSnapshot
import com.buddhilive.aira.model.MEDGEMMA_MODEL_REPO
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.ModelDownloadError
import com.buddhilive.aira.model.ModelDownloadErrorKind
import com.buddhilive.aira.model.ModelDownloadResult
import com.buddhilive.aira.model.ModelDownloadStatus
import com.buddhilive.aira.model.ModelFileMetadata
import com.buddhilive.aira.model.PUBMED_MAX_RESULTS
import com.buddhilive.aira.model.PUBMED_QUERY_SYSTEM_PROMPT
import com.buddhilive.aira.model.Patient
import com.buddhilive.aira.model.PubMedArticle
import com.buddhilive.aira.model.PubMedGrounding
import com.buddhilive.aira.model.PubMedKeyValidationResult
import com.buddhilive.aira.model.PubMedKeyValidationStatus
import com.buddhilive.aira.model.PubMedSearchResult
import com.buddhilive.aira.model.SystemFeasibility
import com.buddhilive.aira.model.ThemeMode
import com.buddhilive.aira.model.TokenValidationResult
import com.buddhilive.aira.model.buildCompactionChunks
import com.buddhilive.aira.model.buildCompactionPrompt
import com.buddhilive.aira.model.buildPatientChatContextBlock
import com.buddhilive.aira.model.estimateConversationContextTokens
import com.buddhilive.aira.model.estimateTextTokens
import com.buddhilive.aira.model.evaluateSystemFeasibility
import com.buddhilive.aira.model.messagesAfterCutoff
import com.buddhilive.aira.pickAttachments
import com.buddhilive.aira.refreshAvailableRamBytes
import com.buddhilive.aira.registerPatientRecordTools
import com.buddhilive.aira.searchPubMed
import com.buddhilive.aira.streamInference
import com.buddhilive.aira.summarizeForCompaction
import com.buddhilive.aira.validateHfTokenAndRepo
import com.buddhilive.aira.validatePubMedApiKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

    var attachmentErrors by mutableStateOf<List<String>>(emptyList())
        private set

    var streamingMessageId by mutableStateOf<String?>(null)
        private set

    var isSearchingPubMed by mutableStateOf(false)
        private set

    var newChatPubMedEnabled by mutableStateOf(false)
        private set

    var newChatPatientId by mutableStateOf<String?>(null)
        private set

    var newChatPatientName by mutableStateOf<String?>(null)
        private set

    var pendingSwitchPatient by mutableStateOf<Patient?>(null)
        private set

    var pubmedKeyValidationStatus by mutableStateOf(PubMedKeyValidationStatus.IDLE)
        private set

    var pubmedKeyValidationMessage by mutableStateOf<String?>(null)
        private set

    var isCompacting by mutableStateOf(false)
        private set

    var compactionProgressText by mutableStateOf<String?>(null)
        private set

    var compactionError by mutableStateOf<CompactionError?>(null)
        private set

    var engineStatus by mutableStateOf(EngineStatus.UNLOADED)
        private set

    var activeEngineBackend by mutableStateOf<InferenceBackend?>(null)
        private set

    var usedCpuFallback by mutableStateOf(false)
        private set

    var engineErrorMessage by mutableStateOf<String?>(null)
        private set

    var systemFeasibility by mutableStateOf<SystemFeasibility?>(null)
        private set

    var isAnalyzingSystem by mutableStateOf(false)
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
    private var compactionJob: Job? = null
    private var engineInitJob: Job? = null
    private var validationJob: Job? = null
    private var pubmedValidationJob: Job? = null
    private var downloadJob: Job? = null
    private var systemAnalysisJob: Job? = null
    private var nextIdCounter = 1L
    private var compactionDismissedConvId: String? = null

    val activeConversation: Conversation?
        get() = conversations.firstOrNull { it.id == activeConversationId }

    val activePubMedEnabled: Boolean
        get() = activeConversation?.pubmedEnabled ?: newChatPubMedEnabled

    val activePatientId: String?
        get() = activeConversation?.patientId ?: newChatPatientId

    val activePatientName: String?
        get() {
            val conv = activeConversation
            return if (conv != null) {
                conv.patientId?.let { getPatient(it)?.fullName } ?: conv.patientNameSnapshot
            } else {
                newChatPatientName
            }
        }

    val isActivePatientDeleted: Boolean
        get() {
            val conv = activeConversation ?: return false
            return conv.patientId == null && !conv.patientNameSnapshot.isNullOrBlank()
        }

    val isActivePatientLocked: Boolean
        get() {
            val conv = activeConversation ?: return false
            return conv.messages.isNotEmpty() && (conv.patientId != null || !conv.patientNameSnapshot.isNullOrBlank())
        }

    val sortedConversations: List<Conversation>
        get() = conversations.sortedByDescending { it.updatedAtMs }

    val isStreaming: Boolean
        get() = streamingMessageId != null

    val contextUsage: ContextUsageSnapshot
        get() {
            val conv = activeConversation
            val limit = settings.contextLengthTokens
            if (conv == null) {
                val sysTokens = estimateTextTokens(settings.systemPrompt) + 12
                return ContextUsageSnapshot(
                    usedTokens = sysTokens,
                    limitTokens = limit,
                    isExact = false,
                )
            }
            val exact = conv.contextTokens
            return if (exact != null && exact > 0) {
                ContextUsageSnapshot(
                    usedTokens = exact,
                    limitTokens = limit,
                    isExact = true,
                )
            } else {
                ContextUsageSnapshot(
                    usedTokens = estimateConversationContextTokens(
                        systemPrompt = settings.systemPrompt,
                        compaction = conv.compaction,
                        messages = conv.messages,
                    ),
                    limitTokens = limit,
                    isExact = false,
                )
            }
        }

    val canCompactNow: Boolean
        get() {
            val conv = activeConversation ?: return false
            if (!isEngineReady || isStreaming || isCompacting) return false
            val uncompacted = messagesAfterCutoff(conv.messages, conv.compaction?.cutoffMessageId)
            return uncompacted.any { msg ->
                if (msg.role == MessageRole.ASSISTANT) msg.error == null && msg.content.isNotBlank()
                else msg.content.isNotBlank() || msg.attachments.isNotEmpty()
            }
        }

    var externalEngineBusy by mutableStateOf(false)

    val isComposerInputEnabled: Boolean
        get() = isModelReady && !isCompacting && !externalEngineBusy && compactionError?.isOverLimit != true

    val isModelReady: Boolean
        get() = modelDownloadStatus == ModelDownloadStatus.READY && installedModelFilename != null

    val isEngineReady: Boolean
        get() = isModelReady && engineStatus == EngineStatus.READY

    val isDownloadActive: Boolean
        get() = modelDownloadStatus == ModelDownloadStatus.DOWNLOADING ||
            modelDownloadStatus == ModelDownloadStatus.CHECKING

    init {
        registerPatientRecordTools()
        val loaded = AiraStore.load()
        if (loaded != null) {
            conversations = loaded.conversations
            settings = loaded.settings
            sidebarCollapsed = loaded.sidebarCollapsed
            activeConversationId = loaded.conversations.maxByOrNull { it.updatedAtMs }?.id
        }
        refreshLocalModelState()
        reanalyzeSystemHardware()
    }

    fun reanalyzeSystemHardware() {
        systemAnalysisJob?.cancel()
        isAnalyzingSystem = true
        systemAnalysisJob = scope.launch {
            try {
                val hardware = analyzeSystemHardware()
                val feasibility = evaluateSystemFeasibility(hardware)
                systemFeasibility = feasibility
                val clamped = applyFeasibilityClamping(feasibility)
                if (clamped && isModelReady) {
                    reloadEngine()
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                isAnalyzingSystem = false
            }
        }
    }

    private fun refreshFreeRamInSettings() {
        val current = systemFeasibility
        if (current == null) {
            if (!isAnalyzingSystem) {
                reanalyzeSystemHardware()
            }
            return
        }
        val latestFree = refreshAvailableRamBytes() ?: return
        if (latestFree != current.hardware.availableRamBytes) {
            systemFeasibility = current.copy(
                hardware = current.hardware.copy(availableRamBytes = latestFree),
            )
        }
    }

    private fun applyFeasibilityClamping(feasibility: SystemFeasibility): Boolean {
        val nextBackend = feasibility.clampBackend(settings.backend)
        val nextContextTokens = feasibility.clampContextTokens(settings.contextLengthTokens, nextBackend)
        val changed = nextBackend != settings.backend || nextContextTokens != settings.contextLengthTokens
        if (changed) {
            val ctxChanged = nextContextTokens != settings.contextLengthTokens
            settings = settings.copy(
                backend = nextBackend,
                contextLengthTokens = nextContextTokens,
            )
            if (ctxChanged) {
                conversations = conversations.map { it.copy(contextTokens = null) }
                compactionDismissedConvId = null
                compactionError = null
            }
            persistSettings()
        }
        return changed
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
                persistSettings()
            }
            ensureEngineInitialized(forceReload = false)
        } else {
            installedModelFilename = null
            installedModelSizeBytes = 0L
            partialModelSizeBytes = local.partialSizeBytes
            unloadEngine()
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
                persistSettings()
            }
        }
    }

    fun ensureEngineInitialized(forceReload: Boolean = false) {
        val filename = installedModelFilename ?: return
        if (!forceReload && (engineStatus == EngineStatus.READY || engineStatus == EngineStatus.LOADING)) {
            return
        }
        if (isStreaming) {
            stopStreaming()
        }

        engineInitJob?.cancel()
        engineStatus = EngineStatus.LOADING
        engineErrorMessage = null
        usedCpuFallback = false

        val config = InferenceConfigSnapshot(
            modelPath = getInstalledModelPath(filename),
            backend = settings.backend,
            mtpEnabled = settings.mtpEnabled,
            contextLengthTokens = settings.contextLengthTokens,
        )

        engineInitJob = scope.launch {
            try {
                val result = initializeInferenceEngine(config)
                if (result.success) {
                    engineStatus = EngineStatus.READY
                    activeEngineBackend = result.activeBackend
                    usedCpuFallback = result.usedFallback
                    if (result.mtpUnsupportedFallback && settings.mtpEnabled) {
                        settings = settings.copy(mtpEnabled = false)
                        persistSettings()
                    }
                    val notices = buildList {
                        if (result.usedFallback) add("GPU unavailable — running on CPU.")
                        if (result.mtpUnsupportedFallback) {
                            add("MTP drafter not found in this model — disabled automatically.")
                        }
                    }
                    engineErrorMessage = notices.joinToString(" ").ifBlank { null }
                    maybeAutoCompactActiveConversation()
                } else {
                    engineStatus = EngineStatus.ERROR
                    activeEngineBackend = null
                    engineErrorMessage = result.errorMessage ?: "Failed to initialize MedGemma 2 engine."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                engineStatus = EngineStatus.ERROR
                activeEngineBackend = null
                engineErrorMessage = e.message ?: "Failed to initialize MedGemma 2 engine."
            }
        }
    }

    fun reloadEngine() {
        if (!isModelReady) return
        ensureEngineInitialized(forceReload = true)
    }

    fun ensureEngineReadyForExternalTask() {
        if (!isModelReady) return
        if (engineStatus != EngineStatus.READY && engineStatus != EngineStatus.LOADING) {
            ensureEngineInitialized(forceReload = false)
        }
    }

    private fun unloadEngine() {
        engineInitJob?.cancel()
        engineInitJob = null
        cancelCompaction()
        if (isStreaming) {
            stopStreaming()
        }
        closeInferenceEngine()
        engineStatus = EngineStatus.UNLOADED
        activeEngineBackend = null
        usedCpuFallback = false
        engineErrorMessage = null
    }

    fun dispose() {
        cancelCompaction()
        streamingJob?.cancel()
        engineInitJob?.cancel()
        systemAnalysisJob?.cancel()
        cancelActiveInference()
        closeInferenceEngine()
    }

    private fun generateId(prefix: String): String {
        nextIdCounter++
        return "$prefix-${currentTimeMillis()}-$nextIdCounter"
    }

    private fun persistSettings() {
        AiraStore.saveSettings(settings, sidebarCollapsed)
    }

    private fun persistConversation(conversationId: String) {
        val conv = conversations.firstOrNull { it.id == conversationId } ?: return
        AiraStore.saveConversation(conv)
    }

    fun toggleSidebar() {
        sidebarCollapsed = !sidebarCollapsed
        persistSettings()
    }

    fun openSettings() {
        showSettingsDialog = true
        refreshFreeRamInSettings()
    }

    fun closeSettings() {
        showSettingsDialog = false
    }

    fun updateInput(text: String) {
        inputText = text
    }

    fun dismissAttachmentErrors() {
        attachmentErrors = emptyList()
    }

    fun attachFilesFromPicker() {
        if (!isComposerInputEnabled) return
        val result = pickAttachments(pendingAttachments)
        if (result.accepted.isNotEmpty()) {
            pendingAttachments = pendingAttachments + result.accepted
        }
        attachmentErrors = result.rejectedMessages
    }

    fun removePendingAttachment(id: String) {
        pendingAttachments = pendingAttachments.filterNot { it.id == id }
    }

    fun startNewChat() {
        cancelCompaction()
        stopStreaming()
        activeConversationId = null
        newChatPubMedEnabled = false
        newChatPatientId = null
        newChatPatientName = null
        pendingSwitchPatient = null
        compactionError = null
        compactionDismissedConvId = null
        inputText = ""
        pendingAttachments = emptyList()
        attachmentErrors = emptyList()
    }

    fun startNewChatWithPatient(patient: Patient) {
        startNewChat()
        newChatPatientId = patient.id
        newChatPatientName = patient.fullName
    }

    fun selectPatientForChat(patient: Patient) {
        if (isActivePatientLocked) {
            if (activePatientId != patient.id) {
                pendingSwitchPatient = patient
            }
            return
        }
        val conv = activeConversation
        if (conv == null) {
            newChatPatientId = patient.id
            newChatPatientName = patient.fullName
        } else {
            conversations = conversations.map { c ->
                if (c.id == conv.id) {
                    c.copy(patientId = patient.id, patientNameSnapshot = patient.fullName)
                } else {
                    c
                }
            }
            persistConversation(conv.id)
        }
    }

    fun clearPendingChatPatient() {
        if (isActivePatientLocked) return
        val conv = activeConversation
        if (conv == null) {
            newChatPatientId = null
            newChatPatientName = null
        } else {
            conversations = conversations.map { c ->
                if (c.id == conv.id) c.copy(patientId = null, patientNameSnapshot = null) else c
            }
            persistConversation(conv.id)
        }
    }

    fun dismissPatientSwitchPrompt() {
        pendingSwitchPatient = null
    }

    fun confirmPatientSwitchToNewChat() {
        val target = pendingSwitchPatient ?: return
        pendingSwitchPatient = null
        startNewChatWithPatient(target)
    }

    fun onPatientDeleted(patientId: String) {
        if (newChatPatientId == patientId) {
            newChatPatientId = null
            newChatPatientName = null
        }
        conversations = conversations.map { conv ->
            if (conv.patientId == patientId) conv.copy(patientId = null) else conv
        }
    }

    fun togglePubMedEnabled() {
        val conv = activeConversation
        if (conv == null) {
            newChatPubMedEnabled = !newChatPubMedEnabled
        } else {
            val next = !conv.pubmedEnabled
            conversations = conversations.map { c ->
                if (c.id == conv.id) c.copy(pubmedEnabled = next) else c
            }
            persistConversation(conv.id)
        }
    }

    fun selectConversation(id: String) {
        if (activeConversationId == id) return
        cancelCompaction()
        stopStreaming()
        activeConversationId = id
        compactionError = null
        compactionDismissedConvId = null
        pendingAttachments = emptyList()
        attachmentErrors = emptyList()
        maybeAutoCompactActiveConversation()
    }

    fun renameConversation(id: String, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        conversations = conversations.map { conv ->
            if (conv.id == id) conv.copy(title = cleaned) else conv
        }
        persistConversation(id)
    }

    fun deleteConversation(id: String) {
        if (activeConversationId == id) {
            cancelCompaction()
            stopStreaming()
            activeConversationId = null
            compactionError = null
            compactionDismissedConvId = null
        }
        conversations = conversations.filterNot { it.id == id }
        AiraStore.deleteConversation(id)
    }

    fun clearAllChats() {
        cancelCompaction()
        stopStreaming()
        conversations = emptyList()
        activeConversationId = null
        compactionError = null
        compactionDismissedConvId = null
        AiraStore.clearAll()
    }

    fun sendPromptText(prompt: String) {
        if (!isComposerInputEnabled) return
        inputText = prompt
        sendCurrentMessage()
    }

    fun sendCurrentMessage() {
        if (!isComposerInputEnabled || isStreaming) return
        val prompt = inputText.trim()
        val rawAttachments = pendingAttachments
        if (prompt.isEmpty() && rawAttachments.isEmpty()) return

        val now = currentTimeMillis()
        val existing = activeConversation
        val targetConvId = existing?.id ?: generateId("conv")

        // Copy attachments into ~/.aira/attachments/<conversationId>/ so history remains intact
        val storedAttachments = copyAttachmentsToConversation(targetConvId, rawAttachments)

        val userMessage = ChatMessage(
            id = generateId("msg"),
            role = MessageRole.USER,
            content = prompt,
            timestampMs = now,
            attachments = storedAttachments,
        )

        val assistantId = generateId("msg")
        val assistantPlaceholder = ChatMessage(
            id = assistantId,
            role = MessageRole.ASSISTANT,
            content = "",
            timestampMs = now + 1,
        )

        val priorHistory: List<ChatMessage>
        if (existing == null) {
            priorHistory = emptyList()
            val autoTitle = prompt.ifBlank {
                storedAttachments.firstOrNull()?.name ?: "New Research Chat"
            }.take(42).let { if (prompt.length > 42) "$it…" else it }

            val newConv = Conversation(
                id = targetConvId,
                title = autoTitle,
                messages = listOf(userMessage, assistantPlaceholder),
                updatedAtMs = now,
                pubmedEnabled = newChatPubMedEnabled,
                patientId = newChatPatientId,
                patientNameSnapshot = newChatPatientName,
            )
            conversations = listOf(newConv) + conversations
            activeConversationId = targetConvId
            newChatPatientId = null
            newChatPatientName = null
        } else {
            priorHistory = existing.messages
            conversations = conversations.map { conv ->
                if (conv.id == targetConvId) {
                    conv.copy(
                        messages = conv.messages + userMessage + assistantPlaceholder,
                        updatedAtMs = now,
                        contextTokens = null,
                    )
                } else {
                    conv
                }
            }
        }

        inputText = ""
        pendingAttachments = emptyList()
        attachmentErrors = emptyList()
        // Save immediately when user sends a message
        persistConversation(targetConvId)

        launchGeneration(
            conversationId = targetConvId,
            assistantMessageId = assistantId,
            history = priorHistory,
            userMessage = userMessage,
        )
    }

    fun regenerateLastResponse() {
        if (!isModelReady || isStreaming || isCompacting) return
        val conv = activeConversation ?: return
        val lastUserIndex = conv.messages.indexOfLast { it.role == MessageRole.USER }
        if (lastUserIndex == -1) return

        val lastUserMsg = conv.messages[lastUserIndex]
        val priorHistory = conv.messages.take(lastUserIndex)

        // If the turn being regenerated falls behind the compaction cutoff, revert to the prior snapshot
        val updatedCompaction = revertCompactionIfAffected(conv.compaction, priorHistory)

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
                    messages = priorHistory + lastUserMsg + assistantPlaceholder,
                    updatedAtMs = now,
                    compaction = updatedCompaction,
                    contextTokens = null,
                )
            } else {
                c
            }
        }
        compactionError = null
        persistConversation(conv.id)

        launchGeneration(
            conversationId = conv.id,
            assistantMessageId = assistantId,
            history = priorHistory,
            userMessage = lastUserMsg,
            compaction = updatedCompaction,
        )
    }

    private fun revertCompactionIfAffected(
        current: ContextCompactionState?,
        priorHistory: List<ChatMessage>,
    ): ContextCompactionState? {
        if (current == null) return null
        val cutoffStillInPrior = priorHistory.any { it.id == current.cutoffMessageId }
        if (cutoffStillInPrior) return current

        val prevSummary = current.previousSummary
        val prevCutoffId = current.previousCutoffMessageId
        return if (!prevSummary.isNullOrBlank() && !prevCutoffId.isNullOrBlank() &&
            priorHistory.any { it.id == prevCutoffId }
        ) {
            ContextCompactionState(
                summary = prevSummary,
                cutoffMessageId = prevCutoffId,
                compactedAtMs = current.compactedAtMs,
                summaryTokens = current.previousSummaryTokens ?: estimateTextTokens(prevSummary),
            )
        } else {
            null
        }
    }

    private fun launchGeneration(
        conversationId: String,
        assistantMessageId: String,
        history: List<ChatMessage>,
        userMessage: ChatMessage,
        compaction: ContextCompactionState? = conversations.firstOrNull { it.id == conversationId }?.compaction,
    ) {
        if (!isEngineReady) {
            val error = when (engineStatus) {
                EngineStatus.LOADING -> ChatError(
                    kind = ChatErrorKind.ENGINE_NOT_READY,
                    message = "MedGemma 2 is still loading into memory. Please retry in a moment.",
                    canRetry = true,
                    openSettingsHint = false,
                )
                EngineStatus.ERROR -> ChatError(
                    kind = ChatErrorKind.ENGINE_NOT_READY,
                    message = engineErrorMessage ?: "MedGemma 2 engine failed to initialize.",
                    canRetry = true,
                    openSettingsHint = true,
                )
                else -> ChatError(
                    kind = ChatErrorKind.MODEL_MISSING,
                    message = "MedGemma 2 engine is not ready. Open Settings to check model status.",
                    canRetry = true,
                    openSettingsHint = true,
                )
            }
            updateAssistantMessage(conversationId, assistantMessageId) {
                it.copy(error = error, isThinkingDone = true)
            }
            persistConversation(conversationId)
            if (engineStatus != EngineStatus.LOADING) {
                ensureEngineInitialized(forceReload = false)
            }
            return
        }

        streamingJob?.cancel()
        streamingMessageId = assistantMessageId

        val pubmedEnabled = conversations.firstOrNull { it.id == conversationId }?.pubmedEnabled == true
        val shouldSearchPubMed = pubmedEnabled && userMessage.content.isNotBlank()

        val thoughtBuffer = StringBuilder()
        val textBuffer = StringBuilder()
        var thinkingFinished = false
        var turnSucceeded = false
        var reportedTokenCount: Int? = null
        var groundingResult: PubMedGrounding? = null

        streamingJob = scope.launch {
            try {
                var groundedPromptOverride: String? = null
                if (shouldSearchPubMed) {
                    isSearchingPubMed = true
                    val fetched = runPubMedGroundingPipeline(
                        history = history,
                        userPrompt = userMessage.content,
                    )
                    isSearchingPubMed = false
                    groundingResult = fetched
                    updateAssistantMessage(conversationId, assistantMessageId) { msg ->
                        msg.copy(pubmedGrounding = fetched)
                    }
                    if (fetched.articles.isNotEmpty()) {
                        groundedPromptOverride = buildGroundedUserPrompt(
                            userPrompt = userMessage.content,
                            articles = fetched.articles,
                        )
                    }
                }

                val convForPrompt = conversations.firstOrNull { it.id == conversationId }
                val patientContextBlock = convForPrompt?.patientId?.let { pid ->
                    getPatient(pid)?.let { pat ->
                        val approved = listMedicalRecords(pid, includePending = false)
                        val ambientNotes = listAmbientNotesForPatient(pid)
                        buildPatientChatContextBlock(pat, approved, ambientNotes)
                    }
                }.orEmpty()
                val effectiveSystemPrompt = settings.systemPrompt + patientContextBlock

                val request = GenerationRequest(
                    conversationId = conversationId,
                    history = history,
                    userMessage = userMessage,
                    thinkingEnabled = settings.thinkingEnabled,
                    systemPrompt = effectiveSystemPrompt,
                    contextLengthTokens = settings.contextLengthTokens,
                    compaction = compaction,
                    groundedUserPromptOverride = groundedPromptOverride,
                    forceRebuildConversation = groundedPromptOverride != null,
                )

                streamInference(request).collect { chunk ->
                    if (chunk.thoughtDelta.isNotEmpty()) {
                        thoughtBuffer.append(chunk.thoughtDelta)
                    }
                    if (chunk.textDelta.isNotEmpty()) {
                        if (!thinkingFinished) {
                            thinkingFinished = true
                        }
                        textBuffer.append(chunk.textDelta)
                    }
                    if (chunk.tokenCount != null && chunk.tokenCount > 0) {
                        reportedTokenCount = chunk.tokenCount
                    }
                    updateAssistantMessage(conversationId, assistantMessageId) { msg ->
                        msg.copy(
                            reasoning = thoughtBuffer.toString(),
                            content = textBuffer.toString(),
                            isThinkingDone = thinkingFinished,
                            pubmedGrounding = groundingResult,
                        )
                    }
                }
                updateAssistantMessage(conversationId, assistantMessageId) { msg ->
                    msg.copy(
                        reasoning = thoughtBuffer.toString(),
                        content = textBuffer.toString(),
                        isThinkingDone = true,
                        pubmedGrounding = groundingResult,
                    )
                }
                if (reportedTokenCount != null && groundedPromptOverride == null) {
                    updateConversationContextTokens(conversationId, reportedTokenCount)
                }
                turnSucceeded = true
            } catch (e: CancellationException) {
                isSearchingPubMed = false
                updateAssistantMessage(conversationId, assistantMessageId) { msg ->
                    msg.copy(
                        reasoning = thoughtBuffer.toString(),
                        content = textBuffer.toString(),
                        isThinkingDone = true,
                        isStopped = true,
                        pubmedGrounding = groundingResult,
                    )
                }
                throw e
            } catch (t: Throwable) {
                isSearchingPubMed = false
                val chatError = mapGenerationError(t)
                updateAssistantMessage(conversationId, assistantMessageId) { msg ->
                    msg.copy(
                        reasoning = thoughtBuffer.toString(),
                        content = textBuffer.toString(),
                        isThinkingDone = true,
                        error = chatError,
                        pubmedGrounding = groundingResult,
                    )
                }
            } finally {
                isSearchingPubMed = false
                if (streamingMessageId == assistantMessageId) {
                    streamingMessageId = null
                }
                persistConversation(conversationId)
                if (turnSucceeded && activeConversationId == conversationId) {
                    compactionDismissedConvId = null
                    maybeAutoCompactActiveConversation()
                }
            }
        }
    }

    private suspend fun runPubMedGroundingPipeline(
        history: List<ChatMessage>,
        userPrompt: String,
    ): PubMedGrounding {
        val contextSnippet = history
            .filter { it.error == null && it.content.isNotBlank() }
            .takeLast(4)
            .joinToString("\n") { msg ->
                val role = if (msg.role == MessageRole.USER) "User" else "Assistant"
                "$role: ${msg.content.trim().take(240)}"
            }
        val queryPrompt = buildString {
            if (contextSnippet.isNotBlank()) {
                append("Recent conversation context:\n")
                append(contextSnippet)
                append("\n\n")
            }
            append("Current user question:\n")
            append(userPrompt.trim())
        }

        val generatedQuery = try {
            cleanPubMedQuery(
                generatePubMedQuery(
                    systemPrompt = PUBMED_QUERY_SYSTEM_PROMPT,
                    prompt = queryPrompt,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            ""
        }

        val primaryQuery = generatedQuery.ifBlank { simplifyPubMedQuery(userPrompt) }
        if (primaryQuery.isBlank()) {
            return PubMedGrounding(
                query = "",
                fallbackNotice = "Could not build a PubMed query. Answering without PubMed grounding.",
            )
        }

        val apiKey = settings.pubmedApiKey.trim()
        val firstResult = searchPubMed(primaryQuery, apiKey, PUBMED_MAX_RESULTS)
        if (firstResult is PubMedSearchResult.Success) {
            return PubMedGrounding(
                query = firstResult.query,
                articles = firstResult.articles,
            )
        }
        if (firstResult is PubMedSearchResult.Error) {
            return PubMedGrounding(
                query = firstResult.query,
                fallbackNotice = "PubMed unavailable (${firstResult.message}). Answering without PubMed grounding.",
            )
        }

        // Auto-retry once with a simplified keyword query on 0 hits
        val fallbackQuery = simplifyPubMedQuery(primaryQuery)
            .takeIf { it.isNotBlank() && !it.equals(primaryQuery, ignoreCase = true) }
            ?: simplifyPubMedQuery(userPrompt).takeIf {
                it.isNotBlank() && !it.equals(primaryQuery, ignoreCase = true)
            }

        if (fallbackQuery != null) {
            val retryResult = searchPubMed(fallbackQuery, apiKey, PUBMED_MAX_RESULTS)
            return when (retryResult) {
                is PubMedSearchResult.Success -> PubMedGrounding(
                    query = retryResult.query,
                    articles = retryResult.articles,
                )
                is PubMedSearchResult.NoResults -> PubMedGrounding(
                    query = retryResult.query,
                    fallbackNotice = "No matching PubMed articles found (also tried \"$fallbackQuery\"). Answering without PubMed grounding.",
                )
                is PubMedSearchResult.Error -> PubMedGrounding(
                    query = retryResult.query,
                    fallbackNotice = "PubMed unavailable (${retryResult.message}). Answering without PubMed grounding.",
                )
            }
        }

        return PubMedGrounding(
            query = primaryQuery,
            fallbackNotice = "No matching PubMed articles found. Answering without PubMed grounding.",
        )
    }

    private fun cleanPubMedQuery(raw: String): String {
        val firstLine = raw.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
        return firstLine
            .removePrefix("Query:")
            .removePrefix("query:")
            .trim()
            .trim('`', '"', '\'')
            .replace(Regex("[.?!;]+$"), "")
            .trim()
    }

    private fun simplifyPubMedQuery(text: String): String {
        val stopWords = setOf(
            "the", "a", "an", "and", "or", "not", "of", "for", "to", "in", "on", "with", "at", "by",
            "from", "is", "are", "was", "were", "be", "been", "being", "what", "which", "who", "how",
            "why", "when", "where", "does", "do", "did", "can", "could", "should", "would", "about",
            "between", "into", "this", "that", "these", "those", "there", "their", "have", "has", "had",
            "explain", "describe", "compare", "tell", "me", "please", "latest", "recent", "research",
            "studies", "study", "evidence", "pubmed", "paper", "papers", "article", "articles",
        )
        return text
            .replace(Regex("[^a-zA-Z0-9\\s-]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.length >= 3 && it.lowercase() !in stopWords }
            .distinctBy { it.lowercase() }
            .take(4)
            .joinToString(" ")
    }

    private fun buildGroundedUserPrompt(
        userPrompt: String,
        articles: List<PubMedArticle>,
    ): String = buildString {
        append("[PubMed Literature Context]\n")
        append(
            "Use the PubMed articles below to ground your response. " +
                "Cite supporting statements inline using bracketed numbers like [1] or [2]. " +
                "Do NOT fabricate citations or PMIDs not listed below.\n\n",
        )
        articles.forEach { article ->
            append("[${article.index}] ${article.title}")
            val meta = listOfNotNull(
                article.authors.takeIf { it.isNotBlank() },
                article.journal.takeIf { it.isNotBlank() },
                article.year.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) append(" — $meta")
            append(" (PMID: ${article.pmid})\n")
            if (article.abstractText.isNotBlank()) {
                append("Abstract: ${article.abstractText}\n")
            }
            append("\n")
        }
        append("[User Question]\n")
        append(userPrompt.trim())
    }

    private fun updateConversationContextTokens(conversationId: String, tokens: Int?) {
        conversations = conversations.map { conv ->
            if (conv.id == conversationId) conv.copy(contextTokens = tokens) else conv
        }
    }

    fun compactActiveConversationNow() {
        val conv = activeConversation ?: return
        if (!isEngineReady || isStreaming || isCompacting) return
        compactionDismissedConvId = null
        startCompaction(conv.id, isAutomatic = false)
    }

    fun retryCompaction() {
        val conv = activeConversation ?: return
        if (!isEngineReady || isStreaming || isCompacting) return
        compactionError = null
        compactionDismissedConvId = null
        startCompaction(conv.id, isAutomatic = false)
    }

    fun dismissCompactionError() {
        val err = compactionError ?: return
        if (err.isOverLimit) return
        compactionDismissedConvId = activeConversationId
        compactionError = null
    }

    fun cancelCompaction() {
        if (isCompacting || compactionJob?.isActive == true) {
            cancelActiveCompaction()
        }
        compactionJob?.cancel()
        compactionJob = null
        isCompacting = false
        compactionProgressText = null
    }

    private fun maybeAutoCompactActiveConversation() {
        val conv = activeConversation ?: return
        if (!isEngineReady || isStreaming || isCompacting) return
        if (compactionDismissedConvId == conv.id) return
        if (conv.messages.isEmpty()) return

        val lastMsg = conv.messages.lastOrNull()
        if (lastMsg != null && lastMsg.role == MessageRole.ASSISTANT && (lastMsg.error != null || lastMsg.isStopped)) {
            return
        }

        val usage = contextUsage
        if (usage.fraction < COMPACTION_TRIGGER_THRESHOLD) return

        val uncompacted = messagesAfterCutoff(conv.messages, conv.compaction?.cutoffMessageId)
        val hasUsableMessages = uncompacted.any { msg ->
            if (msg.role == MessageRole.ASSISTANT) msg.error == null && msg.content.isNotBlank()
            else msg.content.isNotBlank() || msg.attachments.isNotEmpty()
        }
        if (!hasUsableMessages) return

        startCompaction(conv.id, isAutomatic = true)
    }

    private fun startCompaction(conversationId: String, isAutomatic: Boolean) {
        val conv = conversations.firstOrNull { it.id == conversationId } ?: return
        val existingCompaction = conv.compaction
        val targetMessages = messagesAfterCutoff(conv.messages, existingCompaction?.cutoffMessageId)
        val chunkBudget = (settings.contextLengthTokens * COMPACTION_CHUNK_BUDGET_RATIO)
            .toInt()
            .coerceAtLeast(1024)
        val chunks = buildCompactionChunks(
            messages = targetMessages,
            existingSummary = existingCompaction?.summary,
            chunkTokenBudget = chunkBudget,
        )
        if (chunks.isEmpty()) return

        compactionJob?.cancel()
        isCompacting = true
        compactionError = null
        compactionProgressText = if (chunks.size > 1) {
            "Compacting conversation context (1/${chunks.size})…"
        } else {
            "Compacting conversation context in the background…"
        }

        compactionJob = scope.launch {
            var rollingSummary = existingCompaction?.summary
            var latestSummaryTokens = existingCompaction?.summaryTokens ?: 0
            try {
                chunks.forEachIndexed { idx, chunk ->
                    if (activeConversationId != conversationId) {
                        throw CancellationException("Switched conversation during compaction.")
                    }
                    compactionProgressText = if (chunks.size > 1) {
                        "Compacting conversation context (${idx + 1}/${chunks.size})…"
                    } else {
                        "Compacting conversation context in the background…"
                    }
                    val prompt = buildCompactionPrompt(
                        previousSummary = rollingSummary,
                        chunk = chunk,
                    )
                    val result = summarizeForCompaction(
                        systemPrompt = COMPACTION_SYSTEM_PROMPT,
                        prompt = prompt,
                    )
                    rollingSummary = result.summary
                    latestSummaryTokens = result.summaryTokens
                }

                val finalSummary = rollingSummary?.trim().orEmpty()
                val cutoffId = chunks.last().last().id
                if (finalSummary.isBlank()) {
                    throw IllegalStateException("MedGemma 2 returned an empty summary.")
                }

                val newCompaction = ContextCompactionState(
                    summary = finalSummary,
                    cutoffMessageId = cutoffId,
                    compactedAtMs = currentTimeMillis(),
                    summaryTokens = latestSummaryTokens,
                    previousSummary = existingCompaction?.summary,
                    previousCutoffMessageId = existingCompaction?.cutoffMessageId,
                    previousSummaryTokens = existingCompaction?.summaryTokens,
                )

                conversations = conversations.map { c ->
                    if (c.id == conversationId) {
                        c.copy(
                            compaction = newCompaction,
                            contextTokens = null,
                        )
                    } else {
                        c
                    }
                }
                persistConversation(conversationId)
                compactionError = null
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (activeConversationId == conversationId) {
                    val overLimit = contextUsage.isOverLimit
                    val prefix = if (isAutomatic) "Auto-compaction failed" else "Compaction failed"
                    val detail = formatCompactionError(t)
                    compactionError = CompactionError(
                        message = "$prefix: $detail",
                        isOverLimit = overLimit,
                    )
                }
            } finally {
                if (activeConversationId == conversationId || !isCompacting) {
                    isCompacting = false
                    compactionProgressText = null
                }
                compactionJob = null
            }
        }
    }

    private fun formatCompactionError(t: Throwable): String {
        val raw = t.message?.takeIf { it.isNotBlank() } ?: t::class.simpleName ?: "Unknown error"
        return when {
            raw.contains("out of memory", ignoreCase = true) ||
                raw.contains("oom", ignoreCase = true) ->
                "Insufficient memory to summarize this conversation. Try increasing Context Length in Settings or retrying."
            raw.contains("not initialized", ignoreCase = true) ->
                "MedGemma 2 engine is not ready. Wait a moment and retry."
            else -> raw
        }
    }

    private fun mapGenerationError(t: Throwable): ChatError {
        val raw = t.message?.takeIf { it.isNotBlank() } ?: t::class.simpleName ?: "Unknown error"
        return when {
            raw.contains("out of memory", ignoreCase = true) ||
                raw.contains("oom", ignoreCase = true) -> ChatError(
                kind = ChatErrorKind.OUT_OF_MEMORY,
                message = "Ran out of memory while generating. Try a shorter prompt, fewer attachments, or 8K context in Settings.",
                canRetry = true,
                openSettingsHint = true,
            )
            raw.contains("context", ignoreCase = true) ||
                raw.contains("max_num_tokens", ignoreCase = true) ||
                raw.contains("token limit", ignoreCase = true) -> ChatError(
                kind = ChatErrorKind.CONTEXT_LIMIT,
                message = "Conversation exceeded the configured context length. Start a new chat or increase context length in Settings.",
                canRetry = false,
                openSettingsHint = true,
            )
            raw.contains("attachment", ignoreCase = true) ||
                raw.contains("image", ignoreCase = true) ||
                raw.contains("audio", ignoreCase = true) -> ChatError(
                kind = ChatErrorKind.INVALID_ATTACHMENT,
                message = "Could not process an attached file: $raw",
                canRetry = true,
                openSettingsHint = false,
            )
            raw.contains("not initialized", ignoreCase = true) -> ChatError(
                kind = ChatErrorKind.ENGINE_NOT_READY,
                message = "MedGemma 2 engine is not initialized. Retry or check Settings.",
                canRetry = true,
                openSettingsHint = true,
            )
            else -> ChatError(
                kind = ChatErrorKind.GENERATION_FAILED,
                message = "Generation failed: $raw",
                canRetry = true,
                openSettingsHint = false,
            )
        }
    }

    private fun updateAssistantMessage(
        conversationId: String,
        messageId: String,
        transform: (ChatMessage) -> ChatMessage,
    ) {
        conversations = conversations.map { conv ->
            if (conv.id == conversationId) {
                conv.copy(
                    messages = conv.messages.map { msg ->
                        if (msg.id == messageId) transform(msg) else msg
                    },
                )
            } else {
                conv
            }
        }
    }

    fun stopStreaming() {
        val activeId = streamingMessageId
        val convId = activeConversationId
        if (activeId != null) {
            cancelActivePubMedQuery()
            cancelActiveInference()
        }
        streamingJob?.cancel()
        streamingJob = null
        isSearchingPubMed = false
        streamingMessageId = null
        if (activeId != null && convId != null) {
            persistConversation(convId)
        }
    }

    fun updateThemeMode(mode: ThemeMode) {
        settings = settings.copy(themeMode = mode)
        persistSettings()
    }

    fun updateThinkingEnabled(enabled: Boolean) {
        if (settings.thinkingEnabled == enabled) return
        settings = settings.copy(thinkingEnabled = enabled)
        persistSettings()
    }

    fun updateRetainAmbientAudio(enabled: Boolean) {
        if (settings.retainAmbientAudio == enabled) return
        settings = settings.copy(retainAmbientAudio = enabled)
        persistSettings()
    }

    fun updateMtpEnabled(enabled: Boolean) {
        if (settings.mtpEnabled == enabled) return
        settings = settings.copy(mtpEnabled = enabled)
        persistSettings()
        reloadEngine()
    }

    fun updateBackend(backend: InferenceBackend) {
        val feasibility = systemFeasibility
        if (feasibility != null && !feasibility.isBackendFeasible(backend)) return
        val nextContextTokens = feasibility?.clampContextTokens(settings.contextLengthTokens, backend)
            ?: settings.contextLengthTokens
        if (settings.backend == backend && settings.contextLengthTokens == nextContextTokens) return
        val ctxChanged = nextContextTokens != settings.contextLengthTokens
        settings = settings.copy(
            backend = backend,
            contextLengthTokens = nextContextTokens,
        )
        if (ctxChanged) {
            conversations = conversations.map { it.copy(contextTokens = null) }
            compactionDismissedConvId = null
            compactionError = null
        }
        persistSettings()
        reloadEngine()
    }

    fun updateContextLength(tokens: Int) {
        val feasibility = systemFeasibility
        if (feasibility != null) {
            val option = ContextLengthOption.fromTokens(tokens)
            if (!feasibility.isContextOptionFeasible(option, settings.backend)) return
        }
        if (settings.contextLengthTokens == tokens) return
        settings = settings.copy(contextLengthTokens = tokens)
        // Clear stale native token counts so context percentage recalculates immediately
        conversations = conversations.map { it.copy(contextTokens = null) }
        compactionDismissedConvId = null
        compactionError = null
        persistSettings()
        reloadEngine()
    }

    fun updateSystemPrompt(prompt: String) {
        settings = settings.copy(systemPrompt = prompt)
        conversations = conversations.map { it.copy(contextTokens = null) }
        persistSettings()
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
        persistSettings()
    }

    fun updatePubMedApiKey(key: String) {
        val cleaned = key.trim()
        if (cleaned == settings.pubmedApiKey) return
        settings = settings.copy(pubmedApiKey = cleaned)
        pubmedKeyValidationStatus = PubMedKeyValidationStatus.IDLE
        pubmedKeyValidationMessage = null
        persistSettings()
    }

    fun verifyPubMedApiKey() {
        val key = settings.pubmedApiKey.trim()
        if (key.isEmpty()) return
        pubmedValidationJob?.cancel()
        pubmedKeyValidationStatus = PubMedKeyValidationStatus.VALIDATING
        pubmedKeyValidationMessage = "Verifying PubMed API key with NCBI…"
        pubmedValidationJob = scope.launch {
            when (val result = validatePubMedApiKey(key)) {
                is PubMedKeyValidationResult.Valid -> {
                    pubmedKeyValidationStatus = PubMedKeyValidationStatus.VALID
                    pubmedKeyValidationMessage = result.message
                }
                is PubMedKeyValidationResult.Invalid -> {
                    pubmedKeyValidationStatus = PubMedKeyValidationStatus.INVALID
                    pubmedKeyValidationMessage = result.message
                }
                is PubMedKeyValidationResult.Error -> {
                    pubmedKeyValidationStatus = PubMedKeyValidationStatus.ERROR
                    pubmedKeyValidationMessage = result.message
                }
            }
        }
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
                        persistSettings()
                        ensureEngineInitialized(forceReload = true)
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
        // Close LiteRT-LM engine first to release Windows file handles before deleting
        unloadEngine()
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
        persistSettings()
    }
}
