package com.buddhilive.aira

import com.buddhilive.aira.inference.ToolRegistry
import com.buddhilive.aira.model.AttachmentKind
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.ContextCompactionState
import com.buddhilive.aira.model.EngineInitResult
import com.buddhilive.aira.model.GenerationRequest
import com.buddhilive.aira.model.InferenceBackend
import com.buddhilive.aira.model.InferenceConfigSnapshot
import com.buddhilive.aira.model.MAX_IMAGES_PER_MESSAGE
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.StreamChunk
import com.buddhilive.aira.model.SummarizationResult
import com.buddhilive.aira.model.estimateTextTokens
import com.buddhilive.aira.model.messagesAfterCutoff
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SpeculativeDecodingConfig
import com.google.ai.edge.litertlm.SpeculativeDecodingMode
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File

private object LitertLmManager {
    val lock = Any()
    var engine: Engine? = null
    var activeConfig: InferenceConfigSnapshot? = null
    var activeBackend: InferenceBackend? = null

    var activeConversation: Conversation? = null
    var activeConversationId: String? = null
    var activeSystemPrompt: String? = null
    var activeHistoryCount: Int = -1
    var activeLastHistoryMessageId: String? = null
    var activeCompactionCutoffId: String? = null

    var activeCompactionConversation: Conversation? = null
    var activePubMedQueryConversation: Conversation? = null
    var activeTranscriptionConversation: Conversation? = null
    var activeAmbientGenConversation: Conversation? = null
    var activeRecordExtractionConversation: Conversation? = null

    @Volatile
    var cancelRequested: Boolean = false

    @Volatile
    var compactionCancelRequested: Boolean = false

    @Volatile
    var pubMedQueryCancelRequested: Boolean = false

    @Volatile
    var transcriptionCancelRequested: Boolean = false

    @Volatile
    var ambientGenCancelRequested: Boolean = false

    @Volatile
    var recordExtractionCancelRequested: Boolean = false

    @Volatile
    var windowsDxcLoaded: Boolean = false

    fun ensureWindowsDxcLibrariesLoaded() {
        if (windowsDxcLoaded) return
        val dir = findWindowsDxcDir()
        if (dir != null) {
            val dxil = File(dir, "dxil.dll")
            val dxcompiler = File(dir, "dxcompiler.dll")
            runCatching {
                if (dxil.isFile) {
                    System.load(dxil.absolutePath)
                }
                System.load(dxcompiler.absolutePath)
            }
        }
        windowsDxcLoaded = true
    }

    fun cacheDirPath(): String {
        val home = System.getProperty("user.home") ?: "."
        val dir = File(File(home, ".aira"), "litert-cache")
        if (!dir.exists()) dir.mkdirs()
        return dir.absolutePath
    }

    fun closeConversationLocked() {
        runCatching { activeConversation?.close() }
        activeConversation = null
        activeConversationId = null
        activeSystemPrompt = null
        activeHistoryCount = -1
        activeLastHistoryMessageId = null
        activeCompactionCutoffId = null
    }

    fun closeCompactionConversationLocked() {
        runCatching { activeCompactionConversation?.close() }
        activeCompactionConversation = null
    }

    fun closePubMedQueryConversationLocked() {
        runCatching { activePubMedQueryConversation?.close() }
        activePubMedQueryConversation = null
    }

    fun closeTranscriptionConversationLocked() {
        runCatching { activeTranscriptionConversation?.close() }
        activeTranscriptionConversation = null
    }

    fun closeAmbientGenConversationLocked() {
        runCatching { activeAmbientGenConversation?.close() }
        activeAmbientGenConversation = null
    }

    fun closeRecordExtractionConversationLocked() {
        runCatching { activeRecordExtractionConversation?.close() }
        activeRecordExtractionConversation = null
    }

    fun closeAllLocked() {
        closeRecordExtractionConversationLocked()
        closeAmbientGenConversationLocked()
        closeTranscriptionConversationLocked()
        closePubMedQueryConversationLocked()
        closeCompactionConversationLocked()
        closeConversationLocked()
        runCatching { engine?.close() }
        engine = null
        activeConfig = null
        activeBackend = null
    }

    data class InitAttempt(
        val engine: Engine,
        val mtpFallbackUsed: Boolean,
    )

    fun isMtpNotSupportedError(t: Throwable): Boolean {
        val msg = t.message.orEmpty()
        return msg.contains("tf_lite_mtp_drafter", ignoreCase = true) ||
            msg.contains("mtp_drafter", ignoreCase = true)
    }

    fun tryInitRaw(
        config: InferenceConfigSnapshot,
        backend: InferenceBackend,
        mtpEnabled: Boolean,
    ): Engine {
        if (backend == InferenceBackend.GPU) {
            ensureWindowsDxcLibrariesLoaded()
        }
        val litertBackend = when (backend) {
            InferenceBackend.GPU -> Backend.GPU()
            InferenceBackend.CPU, InferenceBackend.AUTO -> Backend.CPU()
        }
        val speculativeConfig = SpeculativeDecodingConfig(
            mode = if (mtpEnabled) SpeculativeDecodingMode.ON else SpeculativeDecodingMode.OFF,
        )
        val engineConfig = EngineConfig(
            modelPath = config.modelPath,
            backend = litertBackend,
            visionBackend = litertBackend,
            audioBackend = Backend.CPU(),
            maxNumTokens = config.contextLengthTokens,
            maxNumImages = MAX_IMAGES_PER_MESSAGE,
            cacheDir = cacheDirPath(),
            speculativeDecodingConfig = speculativeConfig,
        )
        val newEngine = Engine(engineConfig)
        try {
            newEngine.initialize()
            return newEngine
        } catch (t: Throwable) {
            runCatching { newEngine.close() }
            throw t
        }
    }

    fun tryInit(config: InferenceConfigSnapshot, backend: InferenceBackend): InitAttempt {
        return try {
            InitAttempt(
                engine = tryInitRaw(config, backend, config.mtpEnabled),
                mtpFallbackUsed = false,
            )
        } catch (t: Throwable) {
            if (config.mtpEnabled && isMtpNotSupportedError(t)) {
                InitAttempt(
                    engine = tryInitRaw(config, backend, mtpEnabled = false),
                    mtpFallbackUsed = true,
                )
            } else {
                throw t
            }
        }
    }

    fun buildContents(message: ChatMessage, textOverride: String? = null): Contents {
        val parts = mutableListOf<Content>()
        // Per MedGemma 2 guidance: images BEFORE text, audio AFTER text.
        message.attachments
            .filter { it.kind == AttachmentKind.IMAGE && it.localPath.isNotBlank() }
            .forEach { att ->
                val f = File(att.localPath)
                if (f.exists() && f.isFile) {
                    parts += Content.ImageFile(f.absolutePath)
                }
            }

        val text = (textOverride ?: message.content).trim()
        if (text.isNotEmpty()) {
            parts += Content.Text(text)
        } else if (message.attachments.isNotEmpty()) {
            parts += Content.Text("Please analyze the attached file(s).")
        }

        message.attachments
            .filter { it.kind == AttachmentKind.AUDIO && it.localPath.isNotBlank() }
            .forEach { att ->
                val f = File(att.localPath)
                if (f.exists() && f.isFile) {
                    parts += Content.AudioFile(f.absolutePath)
                }
            }

        return Contents.of(parts)
    }

    fun buildInitialMessages(
        history: List<ChatMessage>,
        compaction: ContextCompactionState? = null,
    ): List<Message> {
        val result = mutableListOf<Message>()
        val cutoffValid = compaction != null &&
            compaction.summary.isNotBlank() &&
            history.any { it.id == compaction.cutoffMessageId }

        val replayHistory = if (cutoffValid) {
            result += Message.user(
                Contents.of(
                    "[Compacted conversation context — summarized prior medical discussion]\n\n" +
                        compaction.summary.trim(),
                ),
            )
            result += Message.model(
                "Understood. I have the summarized context from our earlier conversation and will build on it accurately.",
            )
            messagesAfterCutoff(history, compaction.cutoffMessageId)
        } else {
            history
        }

        for (msg in replayHistory) {
            // Skip errored/empty assistant messages and omit old reasoning traces
            if (msg.role == MessageRole.ASSISTANT) {
                if (msg.error != null || msg.content.isBlank()) continue
                result += Message.model(msg.content)
            } else {
                val contents = buildContents(msg)
                if (contents.contents.isNotEmpty()) {
                    result += Message.user(contents)
                }
            }
        }
        return result
    }

    fun extractText(message: Message): String {
        val builder = StringBuilder()
        for (part in message.contents.contents) {
            if (part is Content.Text) {
                builder.append(part.text)
            }
        }
        return builder.toString()
    }

    fun extractThought(message: Message): String {
        return message.channels["thought"]
            ?: message.channels["thinking"]
            ?: ""
    }
}

actual suspend fun initializeInferenceEngine(config: InferenceConfigSnapshot): EngineInitResult =
    withContext(Dispatchers.IO) {
        val modelFile = File(config.modelPath)
        if (!modelFile.exists() || !modelFile.isFile || modelFile.length() <= 0L) {
            return@withContext EngineInitResult(
                success = false,
                errorMessage = "Model file not found at ${config.modelPath}. Please download MedGemma 2 in Settings.",
            )
        }

        runCatching { Engine.setNativeMinLogSeverity(LogSeverity.ERROR) }

        synchronized(LitertLmManager.lock) {
            LitertLmManager.closeAllLocked()

            when (config.backend) {
                InferenceBackend.AUTO -> {
                    val gpuError = try {
                        val attempt = LitertLmManager.tryInit(config, InferenceBackend.GPU)
                        LitertLmManager.engine = attempt.engine
                        LitertLmManager.activeConfig = config
                        LitertLmManager.activeBackend = InferenceBackend.GPU
                        return@withContext EngineInitResult(
                            success = true,
                            activeBackend = InferenceBackend.GPU,
                            usedFallback = false,
                            mtpUnsupportedFallback = attempt.mtpFallbackUsed,
                        )
                    } catch (t: Throwable) {
                        t
                    }

                    // Fall back to CPU automatically
                    try {
                        val attempt = LitertLmManager.tryInit(config, InferenceBackend.CPU)
                        LitertLmManager.engine = attempt.engine
                        LitertLmManager.activeConfig = config
                        LitertLmManager.activeBackend = InferenceBackend.CPU
                        EngineInitResult(
                            success = true,
                            activeBackend = InferenceBackend.CPU,
                            usedFallback = true,
                            mtpUnsupportedFallback = attempt.mtpFallbackUsed,
                            errorMessage = gpuError.message,
                        )
                    } catch (cpuError: Throwable) {
                        EngineInitResult(
                            success = false,
                            errorMessage = formatEngineError(cpuError),
                        )
                    }
                }

                InferenceBackend.GPU -> {
                    try {
                        val attempt = LitertLmManager.tryInit(config, InferenceBackend.GPU)
                        LitertLmManager.engine = attempt.engine
                        LitertLmManager.activeConfig = config
                        LitertLmManager.activeBackend = InferenceBackend.GPU
                        EngineInitResult(
                            success = true,
                            activeBackend = InferenceBackend.GPU,
                            mtpUnsupportedFallback = attempt.mtpFallbackUsed,
                        )
                    } catch (t: Throwable) {
                        EngineInitResult(
                            success = false,
                            errorMessage = "GPU initialization failed: ${formatEngineError(t)}",
                        )
                    }
                }

                InferenceBackend.CPU -> {
                    try {
                        val attempt = LitertLmManager.tryInit(config, InferenceBackend.CPU)
                        LitertLmManager.engine = attempt.engine
                        LitertLmManager.activeConfig = config
                        LitertLmManager.activeBackend = InferenceBackend.CPU
                        EngineInitResult(
                            success = true,
                            activeBackend = InferenceBackend.CPU,
                            mtpUnsupportedFallback = attempt.mtpFallbackUsed,
                        )
                    } catch (t: Throwable) {
                        EngineInitResult(
                            success = false,
                            errorMessage = "CPU initialization failed: ${formatEngineError(t)}",
                        )
                    }
                }
            }
        }
    }

actual fun streamInference(request: GenerationRequest): Flow<StreamChunk> = flow {
    LitertLmManager.cancelRequested = false

    val conversation = synchronized(LitertLmManager.lock) {
        val eng = LitertLmManager.engine
            ?: throw IllegalStateException("Inference engine is not initialized.")

        val lastHistoryId = request.history.lastOrNull()?.id
        val compactionCutoffId = request.compaction?.cutoffMessageId
        val canReuse = !request.forceRebuildConversation &&
            LitertLmManager.activeConversation != null &&
            LitertLmManager.activeConversationId == request.conversationId &&
            LitertLmManager.activeSystemPrompt == request.systemPrompt &&
            LitertLmManager.activeHistoryCount == request.history.size &&
            LitertLmManager.activeLastHistoryMessageId == lastHistoryId &&
            LitertLmManager.activeCompactionCutoffId == compactionCutoffId &&
            LitertLmManager.activeConversation?.isAlive == true

        if (canReuse) {
            LitertLmManager.activeConversation!!
        } else {
            LitertLmManager.closeConversationLocked()
            val systemInstruction = request.systemPrompt.trim().takeIf { it.isNotEmpty() }?.let {
                Contents.of(it)
            }
            val initialMessages = LitertLmManager.buildInitialMessages(
                history = request.history,
                compaction = request.compaction,
            )
            val tools = ToolRegistry.getProviders()
            val convConfig = ConversationConfig(
                systemInstruction = systemInstruction,
                initialMessages = initialMessages,
                tools = tools,
                thinkingConfig = ThinkingConfig(
                    enableThinking = request.thinkingEnabled,
                ),
            )
            val newConv = eng.createConversation(convConfig)
            LitertLmManager.activeConversation = newConv
            LitertLmManager.activeConversationId = request.conversationId
            LitertLmManager.activeSystemPrompt = request.systemPrompt
            LitertLmManager.activeHistoryCount = request.history.size
            LitertLmManager.activeLastHistoryMessageId = lastHistoryId
            LitertLmManager.activeCompactionCutoffId = compactionCutoffId
            newConv
        }
    }

    val userContents = LitertLmManager.buildContents(
        message = request.userMessage,
        textOverride = request.groundedUserPromptOverride,
    )
    if (userContents.contents.isEmpty()) {
        throw IllegalArgumentException("Message has no text or readable attachments.")
    }

    val turnThinking = ThinkingConfig(enableThinking = request.thinkingEnabled)
    var succeeded = false
    try {
        conversation.sendMessageStream(
            contents = userContents,
            thinkingConfig = turnThinking,
        ).collect { msg ->
            if (LitertLmManager.cancelRequested) return@collect
            val thought = LitertLmManager.extractThought(msg)
            val text = LitertLmManager.extractText(msg)
            if (thought.isNotEmpty() || text.isNotEmpty()) {
                emit(StreamChunk(thoughtDelta = thought, textDelta = text))
            }
        }
        succeeded = !LitertLmManager.cancelRequested
        if (succeeded) {
            val tokenCount = runCatching { conversation.getTokenCount() }.getOrNull()
            if (tokenCount != null && tokenCount > 0) {
                emit(StreamChunk(tokenCount = tokenCount))
            }
        }
    } finally {
        synchronized(LitertLmManager.lock) {
            if (succeeded && !request.forceRebuildConversation) {
                // Account for the completed user turn; the assistant turn ID will be passed on next send
                LitertLmManager.activeHistoryCount = -1
            } else {
                // Rebuild on next turn so ephemeral grounded abstracts or cancelled state never linger in KV cache
                LitertLmManager.closeConversationLocked()
            }
        }
    }
}.flowOn(Dispatchers.IO)

actual suspend fun summarizeForCompaction(
    systemPrompt: String,
    prompt: String,
): SummarizationResult = withContext(Dispatchers.IO) {
    LitertLmManager.compactionCancelRequested = false
    val tempConv = synchronized(LitertLmManager.lock) {
        val eng = LitertLmManager.engine
            ?: throw IllegalStateException("Inference engine is not initialized.")
        // Close the active chat session so the single local engine has full KV cache available
        LitertLmManager.closeConversationLocked()
        LitertLmManager.closeCompactionConversationLocked()
        val convConfig = ConversationConfig(
            systemInstruction = systemPrompt.trim().takeIf { it.isNotEmpty() }?.let { Contents.of(it) },
            initialMessages = emptyList(),
            tools = emptyList(),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        eng.createConversation(convConfig).also {
            LitertLmManager.activeCompactionConversation = it
        }
    }

    try {
        if (LitertLmManager.compactionCancelRequested) {
            throw kotlinx.coroutines.CancellationException("Compaction cancelled.")
        }
        val response = tempConv.sendMessage(
            contents = Contents.of(prompt),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        if (LitertLmManager.compactionCancelRequested) {
            throw kotlinx.coroutines.CancellationException("Compaction cancelled.")
        }
        val summary = LitertLmManager.extractText(response).trim()
        if (summary.isBlank()) {
            throw IllegalStateException("MedGemma 2 returned an empty summary.")
        }
        SummarizationResult(
            summary = summary,
            summaryTokens = estimateTextTokens(summary),
        )
    } finally {
        synchronized(LitertLmManager.lock) {
            if (LitertLmManager.activeCompactionConversation === tempConv) {
                LitertLmManager.closeCompactionConversationLocked()
            } else {
                runCatching { tempConv.close() }
            }
        }
    }
}

actual fun cancelActiveCompaction() {
    LitertLmManager.compactionCancelRequested = true
    val conv = synchronized(LitertLmManager.lock) { LitertLmManager.activeCompactionConversation }
    runCatching { conv?.cancelProcess() }
}

actual suspend fun generatePubMedQuery(
    systemPrompt: String,
    prompt: String,
): String = withContext(Dispatchers.IO) {
    LitertLmManager.pubMedQueryCancelRequested = false
    val tempConv = synchronized(LitertLmManager.lock) {
        val eng = LitertLmManager.engine
            ?: throw IllegalStateException("Inference engine is not initialized.")
        // Close active chat session so the single local engine has full KV cache available
        LitertLmManager.closeConversationLocked()
        LitertLmManager.closePubMedQueryConversationLocked()
        val convConfig = ConversationConfig(
            systemInstruction = systemPrompt.trim().takeIf { it.isNotEmpty() }?.let { Contents.of(it) },
            initialMessages = emptyList(),
            tools = emptyList(),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        eng.createConversation(convConfig).also {
            LitertLmManager.activePubMedQueryConversation = it
        }
    }

    try {
        if (LitertLmManager.pubMedQueryCancelRequested) {
            throw kotlinx.coroutines.CancellationException("PubMed query generation cancelled.")
        }
        val response = tempConv.sendMessage(
            contents = Contents.of(prompt),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        if (LitertLmManager.pubMedQueryCancelRequested) {
            throw kotlinx.coroutines.CancellationException("PubMed query generation cancelled.")
        }
        LitertLmManager.extractText(response).trim()
    } finally {
        synchronized(LitertLmManager.lock) {
            if (LitertLmManager.activePubMedQueryConversation === tempConv) {
                LitertLmManager.closePubMedQueryConversationLocked()
            } else {
                runCatching { tempConv.close() }
            }
        }
    }
}

actual fun cancelActivePubMedQuery() {
    LitertLmManager.pubMedQueryCancelRequested = true
    val conv = synchronized(LitertLmManager.lock) { LitertLmManager.activePubMedQueryConversation }
    runCatching { conv?.cancelProcess() }
}

actual suspend fun transcribeAudioChunk(
    wavPath: String,
    prompt: String,
): String = withContext(Dispatchers.IO) {
    LitertLmManager.transcriptionCancelRequested = false
    val audioFile = File(wavPath)
    if (!audioFile.exists() || !audioFile.isFile) {
        throw IllegalArgumentException("Audio chunk not found: $wavPath")
    }
    val tempConv = synchronized(LitertLmManager.lock) {
        val eng = LitertLmManager.engine
            ?: throw IllegalStateException("Inference engine is not initialized.")
        LitertLmManager.closeConversationLocked()
        LitertLmManager.closeTranscriptionConversationLocked()
        val convConfig = ConversationConfig(
            systemInstruction = Contents.of("You are a precise clinical speech-to-text transcription system."),
            initialMessages = emptyList(),
            tools = emptyList(),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        eng.createConversation(convConfig).also {
            LitertLmManager.activeTranscriptionConversation = it
        }
    }

    try {
        if (LitertLmManager.transcriptionCancelRequested) {
            throw kotlinx.coroutines.CancellationException("Transcription cancelled.")
        }
        // Per MedGemma 2 guidance: audio AFTER text
        val contents = Contents.of(
            listOf(
                Content.Text(prompt),
                Content.AudioFile(audioFile.absolutePath),
            ),
        )
        val response = tempConv.sendMessage(
            contents = contents,
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        if (LitertLmManager.transcriptionCancelRequested) {
            throw kotlinx.coroutines.CancellationException("Transcription cancelled.")
        }
        LitertLmManager.extractText(response).trim()
    } finally {
        synchronized(LitertLmManager.lock) {
            if (LitertLmManager.activeTranscriptionConversation === tempConv) {
                LitertLmManager.closeTranscriptionConversationLocked()
            } else {
                runCatching { tempConv.close() }
            }
        }
    }
}

actual fun cancelActiveTranscription() {
    LitertLmManager.transcriptionCancelRequested = true
    val conv = synchronized(LitertLmManager.lock) { LitertLmManager.activeTranscriptionConversation }
    runCatching { conv?.cancelProcess() }
}

actual suspend fun generateStructuredAmbientNote(
    systemPrompt: String,
    prompt: String,
): String = withContext(Dispatchers.IO) {
    LitertLmManager.ambientGenCancelRequested = false
    val tempConv = synchronized(LitertLmManager.lock) {
        val eng = LitertLmManager.engine
            ?: throw IllegalStateException("Inference engine is not initialized.")
        LitertLmManager.closeConversationLocked()
        LitertLmManager.closeAmbientGenConversationLocked()
        val convConfig = ConversationConfig(
            systemInstruction = systemPrompt.trim().takeIf { it.isNotEmpty() }?.let { Contents.of(it) },
            initialMessages = emptyList(),
            tools = emptyList(),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        eng.createConversation(convConfig).also {
            LitertLmManager.activeAmbientGenConversation = it
        }
    }

    try {
        if (LitertLmManager.ambientGenCancelRequested) {
            throw kotlinx.coroutines.CancellationException("Note generation cancelled.")
        }
        val response = tempConv.sendMessage(
            contents = Contents.of(prompt),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        if (LitertLmManager.ambientGenCancelRequested) {
            throw kotlinx.coroutines.CancellationException("Note generation cancelled.")
        }
        LitertLmManager.extractText(response).trim()
    } finally {
        synchronized(LitertLmManager.lock) {
            if (LitertLmManager.activeAmbientGenConversation === tempConv) {
                LitertLmManager.closeAmbientGenConversationLocked()
            } else {
                runCatching { tempConv.close() }
            }
        }
    }
}

actual fun cancelActiveAmbientGeneration() {
    LitertLmManager.ambientGenCancelRequested = true
    val conv = synchronized(LitertLmManager.lock) { LitertLmManager.activeAmbientGenConversation }
    runCatching { conv?.cancelProcess() }
}

actual suspend fun extractRecordBatchWithMedGemma(
    imagePaths: List<String>,
    systemPrompt: String,
    prompt: String,
): String = withContext(Dispatchers.IO) {
    LitertLmManager.recordExtractionCancelRequested = false
    val validFiles = imagePaths.map(::File).filter { it.exists() && it.isFile }
    if (validFiles.isEmpty()) {
        throw IllegalArgumentException("No valid scan images found for extraction.")
    }

    val tempConv = synchronized(LitertLmManager.lock) {
        val eng = LitertLmManager.engine
            ?: throw IllegalStateException("Inference engine is not initialized.")
        LitertLmManager.closeConversationLocked()
        LitertLmManager.closeRecordExtractionConversationLocked()
        val convConfig = ConversationConfig(
            systemInstruction = systemPrompt.trim().takeIf { it.isNotEmpty() }?.let { Contents.of(it) },
            initialMessages = emptyList(),
            tools = emptyList(),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        eng.createConversation(convConfig).also {
            LitertLmManager.activeRecordExtractionConversation = it
        }
    }

    try {
        if (LitertLmManager.recordExtractionCancelRequested) {
            throw kotlinx.coroutines.CancellationException("Record extraction cancelled.")
        }
        val parts = mutableListOf<Content>()
        validFiles.forEach { f ->
            parts += Content.ImageFile(f.absolutePath)
        }
        parts += Content.Text(prompt)

        val response = tempConv.sendMessage(
            contents = Contents.of(parts),
            thinkingConfig = ThinkingConfig(enableThinking = false),
        )
        if (LitertLmManager.recordExtractionCancelRequested) {
            throw kotlinx.coroutines.CancellationException("Record extraction cancelled.")
        }
        LitertLmManager.extractText(response).trim()
    } finally {
        synchronized(LitertLmManager.lock) {
            if (LitertLmManager.activeRecordExtractionConversation === tempConv) {
                LitertLmManager.closeRecordExtractionConversationLocked()
            } else {
                runCatching { tempConv.close() }
            }
        }
    }
}

actual fun cancelActiveRecordExtraction() {
    LitertLmManager.recordExtractionCancelRequested = true
    val conv = synchronized(LitertLmManager.lock) { LitertLmManager.activeRecordExtractionConversation }
    runCatching { conv?.cancelProcess() }
}

actual fun cancelActiveInference() {
    LitertLmManager.cancelRequested = true
    val conv = synchronized(LitertLmManager.lock) { LitertLmManager.activeConversation }
    runCatching { conv?.cancelProcess() }
}

actual fun closeInferenceEngine() {
    synchronized(LitertLmManager.lock) {
        LitertLmManager.closeAllLocked()
    }
}

private fun formatEngineError(t: Throwable): String {
    val raw = t.message?.takeIf { it.isNotBlank() } ?: t::class.simpleName ?: "Unknown error"
    return when {
        raw.contains("out of memory", ignoreCase = true) ||
            raw.contains("oom", ignoreCase = true) ||
            raw.contains("allocation", ignoreCase = true) ->
            "Insufficient memory to load MedGemma 2. Try closing other apps or lowering Context Length to 8K."
        else -> raw
    }
}
