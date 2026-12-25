package com.buddhilive.aira.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

@Serializable
enum class MessageRole {
    USER,
    ASSISTANT,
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
)

@Serializable
data class ChatMessage(
    val id: String,
    val role: MessageRole,
    val content: String,
    val timestampMs: Long,
    val attachments: List<AttachedFile> = emptyList(),
)

@Serializable
data class Conversation(
    val id: String,
    val title: String,
    val messages: List<ChatMessage>,
    val updatedAtMs: Long,
)

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val hfToken: String = "",
    val medGemmaDownloaded: Boolean = false,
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

const val MEDGEMMA_MODEL_REPO = "litert-community/medgemma-2-e4b-it-litert-lm"
const val MEDGEMMA_MODEL_DIR_NAME = "medgemma-2-e4b-it.litertlm"
const val MEDGEMMA_MODEL_URL = "https://huggingface.co/$MEDGEMMA_MODEL_REPO"
const val MEDGEMMA_MODEL_SIZE_LABEL = "~2.6 GB (LiteRT-LM)"
