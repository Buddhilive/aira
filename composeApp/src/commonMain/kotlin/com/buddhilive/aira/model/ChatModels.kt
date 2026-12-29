package com.buddhilive.aira.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

@Serializable
enum class InferenceBackend(val label: String) {
    AUTO("Auto"),
    GPU("GPU"),
    CPU("CPU"),
}

enum class ContextLengthOption(val tokens: Int, val label: String) {
    CTX_4K(4096, "4K"),
    CTX_8K(8192, "8K"),
    CTX_16K(16384, "16K"),
    CTX_32K(32768, "32K"),
    ;

    companion object {
        fun fromTokens(tokens: Int): ContextLengthOption =
            entries.firstOrNull { it.tokens == tokens } ?: CTX_8K
    }
}

enum class EngineStatus {
    UNLOADED,
    LOADING,
    READY,
    ERROR,
}

@Serializable
enum class MessageRole {
    USER,
    ASSISTANT,
}

@Serializable
enum class AttachmentKind {
    IMAGE,
    AUDIO,
}

@Serializable
enum class ModelDownloadStatus {
    IDLE,
    CHECKING,
    DOWNLOADING,
    PAUSED,
    ERROR,
    READY,
}

enum class HfTokenValidationStatus {
    IDLE,
    VALIDATING,
    VALID,
    INVALID,
    GATED_ACCESS_DENIED,
    ERROR,
}

enum class PubMedKeyValidationStatus {
    IDLE,
    VALIDATING,
    VALID,
    INVALID,
    ERROR,
}

sealed interface PubMedKeyValidationResult {
    data class Valid(val message: String) : PubMedKeyValidationResult
    data class Invalid(val message: String) : PubMedKeyValidationResult
    data class Error(val message: String) : PubMedKeyValidationResult
}

@Serializable
data class PubMedArticle(
    val index: Int,
    val pmid: String,
    val title: String,
    val authors: String = "",
    val journal: String = "",
    val year: String = "",
    val abstractText: String = "",
) {
    val url: String
        get() = "https://pubmed.ncbi.nlm.nih.gov/$pmid/"
}

@Serializable
data class PubMedGrounding(
    val query: String = "",
    val articles: List<PubMedArticle> = emptyList(),
    val fallbackNotice: String? = null,
)

sealed interface PubMedSearchResult {
    data class Success(
        val query: String,
        val articles: List<PubMedArticle>,
    ) : PubMedSearchResult

    data class NoResults(
        val query: String,
        val message: String,
    ) : PubMedSearchResult

    data class Error(
        val query: String,
        val message: String,
    ) : PubMedSearchResult
}

enum class ModelDownloadErrorKind {
    INVALID_TOKEN,
    GATED_ACCESS_DENIED,
    NETWORK,
    DISK_SPACE,
    VERIFICATION_FAILED,
    UNKNOWN,
}

data class ModelDownloadError(
    val kind: ModelDownloadErrorKind,
    val message: String,
    val httpStatus: Int? = null,
)

data class ModelFileMetadata(
    val filename: String,
    val sizeBytes: Long,
)

data class LocalModelState(
    val installedFile: String? = null,
    val installedSizeBytes: Long = 0L,
    val partialFile: String? = null,
    val partialSizeBytes: Long = 0L,
    val modelsDir: String = "",
)

data class DownloadProgressSnapshot(
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val bytesPerSecond: Double,
    val etaSeconds: Long?,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) {
            (bytesDownloaded.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
}

sealed interface TokenValidationResult {
    data class Valid(
        val username: String,
        val model: ModelFileMetadata,
    ) : TokenValidationResult

    data class InvalidToken(
        val message: String,
    ) : TokenValidationResult

    data class GatedAccessDenied(
        val username: String,
        val message: String,
    ) : TokenValidationResult

    data class NetworkError(
        val message: String,
        val httpStatus: Int? = null,
    ) : TokenValidationResult
}

sealed interface ModelDownloadResult {
    data class Success(
        val filename: String,
        val sizeBytes: Long,
    ) : ModelDownloadResult

    data class Failure(
        val error: ModelDownloadError,
    ) : ModelDownloadResult
}

@Serializable
data class AttachedFile(
    val id: String,
    val name: String,
    val sizeBytes: Long = 0L,
    val kind: AttachmentKind = AttachmentKind.IMAGE,
    val mimeType: String = "",
    val localPath: String = "",
    val durationSeconds: Double? = null,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
)

data class AttachmentPickResult(
    val accepted: List<AttachedFile> = emptyList(),
    val rejectedMessages: List<String> = emptyList(),
)

@Serializable
enum class ChatErrorKind {
    ENGINE_NOT_READY,
    MODEL_MISSING,
    OUT_OF_MEMORY,
    INVALID_ATTACHMENT,
    CONTEXT_LIMIT,
    GENERATION_FAILED,
    UNKNOWN,
}

@Serializable
data class ChatError(
    val kind: ChatErrorKind,
    val message: String,
    val canRetry: Boolean = true,
    val openSettingsHint: Boolean = false,
)

@Serializable
data class ChatMessage(
    val id: String,
    val role: MessageRole,
    val content: String,
    val timestampMs: Long,
    val attachments: List<AttachedFile> = emptyList(),
    val reasoning: String = "",
    val isThinkingDone: Boolean = false,
    val isStopped: Boolean = false,
    val error: ChatError? = null,
    val pubmedGrounding: PubMedGrounding? = null,
)

@Serializable
data class ContextCompactionState(
    val summary: String,
    val cutoffMessageId: String,
    val compactedAtMs: Long,
    val summaryTokens: Int = 0,
    val previousSummary: String? = null,
    val previousCutoffMessageId: String? = null,
    val previousSummaryTokens: Int? = null,
)

data class ContextUsageSnapshot(
    val usedTokens: Int,
    val limitTokens: Int,
    val isExact: Boolean,
) {
    val fraction: Float
        get() = if (limitTokens > 0) (usedTokens.toFloat() / limitTokens.toFloat()).coerceIn(0f, 1f) else 0f

    val percent: Int
        get() = if (limitTokens > 0) ((usedTokens.toLong() * 100L) / limitTokens.toLong()).toInt().coerceAtLeast(0) else 0

    val isWarning: Boolean
        get() = fraction >= 0.50f && fraction < COMPACTION_TRIGGER_THRESHOLD

    val isCritical: Boolean
        get() = fraction >= COMPACTION_TRIGGER_THRESHOLD

    val isOverLimit: Boolean
        get() = usedTokens >= limitTokens
}

data class CompactionError(
    val message: String,
    val isOverLimit: Boolean,
)

data class SummarizationResult(
    val summary: String,
    val summaryTokens: Int,
)

@Serializable
data class Conversation(
    val id: String,
    val title: String,
    val messages: List<ChatMessage>,
    val updatedAtMs: Long,
    val compaction: ContextCompactionState? = null,
    val contextTokens: Int? = null,
    val pubmedEnabled: Boolean = false,
    val patientId: String? = null,
    val patientNameSnapshot: String? = null,
)

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val hfToken: String = "",
    val pubmedApiKey: String = "",
    val medGemmaDownloaded: Boolean = false,
    val thinkingEnabled: Boolean = true,
    val mtpEnabled: Boolean = false,
    val backend: InferenceBackend = InferenceBackend.AUTO,
    val contextLengthTokens: Int = DEFAULT_CONTEXT_LENGTH_TOKENS,
    val systemPrompt: String = DEFAULT_AIRA_SYSTEM_PROMPT,
    val retainAmbientAudio: Boolean = false,
)

@Serializable
data class PersistedAppState(
    val conversations: List<Conversation> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val sidebarCollapsed: Boolean = false,
)

data class PromptSuggestion(
    val title: String,
    val subtitle: String,
    val prompt: String,
)

data class StreamChunk(
    val thoughtDelta: String = "",
    val textDelta: String = "",
    val tokenCount: Int? = null,
)

data class InferenceConfigSnapshot(
    val modelPath: String,
    val backend: InferenceBackend,
    val mtpEnabled: Boolean,
    val contextLengthTokens: Int,
)

data class GenerationRequest(
    val conversationId: String,
    val history: List<ChatMessage>,
    val userMessage: ChatMessage,
    val thinkingEnabled: Boolean,
    val systemPrompt: String,
    val contextLengthTokens: Int,
    val compaction: ContextCompactionState? = null,
    val groundedUserPromptOverride: String? = null,
    val forceRebuildConversation: Boolean = false,
)

data class EngineInitResult(
    val success: Boolean,
    val activeBackend: InferenceBackend? = null,
    val usedFallback: Boolean = false,
    val mtpUnsupportedFallback: Boolean = false,
    val errorMessage: String? = null,
)

const val MEDGEMMA_MODEL_REPO = "litert-community/medgemma-2-e4b-it-litert-lm"
const val MEDGEMMA_MODEL_DIR_NAME = "medgemma-2-e4b-it.litertlm"
const val MEDGEMMA_MODEL_URL = "https://huggingface.co/$MEDGEMMA_MODEL_REPO"
const val MEDGEMMA_MODEL_SIZE_LABEL = "~4.7 GB (LiteRT-LM)"

const val PUBMED_MAX_RESULTS = 5
const val PUBMED_MAX_ABSTRACT_CHARS = 1200
const val NCBI_ACCOUNT_SETTINGS_URL = "https://account.ncbi.nlm.nih.gov/settings/"
const val PUBMED_QUERY_SYSTEM_PROMPT =
    "Convert the user's medical question and recent conversation context into a concise PubMed ESearch query. " +
        "Output ONLY the raw PubMed search query using key medical terms, boolean operators (AND/OR), and optional quotes. " +
        "Do NOT include explanations, markdown, bullet points, or trailing punctuation. Keep it under 12 words."

const val DEFAULT_CONTEXT_LENGTH_TOKENS = 8192
const val COMPACTION_TRIGGER_THRESHOLD = 0.75f
const val COMPACTION_CHUNK_BUDGET_RATIO = 0.60f
const val COMPACTION_SYSTEM_PROMPT =
    "You are summarizing a medical research conversation for context compaction. " +
        "Produce a concise, factual, well-structured rolling summary that preserves all clinically relevant details: " +
        "patient demographics/context, symptoms, timelines, medical history, medications/dosages, allergies, " +
        "lab/imaging findings (including referenced filenames), differential assessments, key answers/conclusions, " +
        "explicit user preferences or instructions, and open questions or next steps. " +
        "Do NOT add new medical advice, fabricate facts, or include meta-commentary. Output only the summary."
const val DEFAULT_AIRA_SYSTEM_PROMPT =
    "You are AIRA, a local medical research assistant powered by MedGemma 2. " +
        "Provide clear, evidence-oriented, well-structured responses for research and educational purposes. " +
        "State uncertainties clearly, never fabricate citations, and remind users that outputs do not replace professional medical advice."

val SUPPORTED_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
val SUPPORTED_AUDIO_EXTENSIONS = setOf("wav", "mp3")
const val MAX_IMAGE_FILE_BYTES = 20L * 1024L * 1024L
const val MAX_AUDIO_FILE_BYTES = 25L * 1024L * 1024L
const val MAX_AUDIO_DURATION_SECONDS = 30.0
const val MAX_IMAGES_PER_MESSAGE = 4
const val MAX_AUDIO_PER_MESSAGE = 1
const val MAX_ATTACHMENTS_PER_MESSAGE = 5
