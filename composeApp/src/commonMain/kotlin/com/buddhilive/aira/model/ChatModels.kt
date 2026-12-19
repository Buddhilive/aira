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
    DOWNLOADING,
    READY,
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
const val MEDGEMMA_MODEL_URL = "https://huggingface.co/$MEDGEMMA_MODEL_REPO"
const val MEDGEMMA_MODEL_SIZE_LABEL = "~2.6 GB (LiteRT-LM)"
