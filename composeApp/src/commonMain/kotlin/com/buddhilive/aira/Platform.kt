package com.buddhilive.aira

import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.AttachmentPickResult
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.DownloadProgressSnapshot
import com.buddhilive.aira.model.EngineInitResult
import com.buddhilive.aira.model.GenerationRequest
import com.buddhilive.aira.model.InferenceConfigSnapshot
import com.buddhilive.aira.model.LocalModelState
import com.buddhilive.aira.model.ModelDownloadResult
import com.buddhilive.aira.model.PersistedAppState
import com.buddhilive.aira.model.PubMedKeyValidationResult
import com.buddhilive.aira.model.PubMedSearchResult
import com.buddhilive.aira.model.StreamChunk
import com.buddhilive.aira.model.SummarizationResult
import com.buddhilive.aira.model.SystemHardwareInfo
import com.buddhilive.aira.model.TokenValidationResult
import kotlinx.coroutines.flow.Flow

interface Platform {
    val name: String
    val osVersion: String
    val architecture: String
    val runtimeVersion: String
}

expect fun getPlatform(): Platform

expect fun currentTimeMillis(): Long

expect fun pickAttachments(existing: List<AttachedFile>): AttachmentPickResult

expect fun copyAttachmentsToConversation(
    conversationId: String,
    attachments: List<AttachedFile>,
): List<AttachedFile>

expect fun deleteConversationAttachments(conversationId: String)

expect fun deleteAllConversationAttachments()

expect fun attachmentFileExists(path: String): Boolean

expect fun loadPersistedState(): PersistedAppState?

expect fun saveSettingsAndUi(settings: AppSettings, sidebarCollapsed: Boolean)

expect fun upsertConversation(conversation: Conversation)

expect fun deleteConversationById(conversationId: String)

expect fun clearAllConversations()

expect fun openExternalUrl(url: String)

expect fun getLitertLmModelsDir(): String

expect fun getInstalledModelPath(filename: String): String

expect fun inspectLocalModel(): LocalModelState

expect suspend fun validateHfTokenAndRepo(token: String, repo: String): TokenValidationResult

expect suspend fun downloadModelFile(
    token: String,
    repo: String,
    filename: String,
    expectedSizeBytes: Long,
    onProgress: (DownloadProgressSnapshot) -> Unit,
): ModelDownloadResult

expect fun deletePartialModelFiles()

expect fun deleteInstalledModel(filename: String): Boolean

expect suspend fun initializeInferenceEngine(config: InferenceConfigSnapshot): EngineInitResult

expect fun streamInference(request: GenerationRequest): Flow<StreamChunk>

expect suspend fun summarizeForCompaction(
    systemPrompt: String,
    prompt: String,
): SummarizationResult

expect fun cancelActiveCompaction()

expect suspend fun generatePubMedQuery(
    systemPrompt: String,
    prompt: String,
): String

expect suspend fun searchPubMed(
    query: String,
    apiKey: String,
    maxResults: Int,
): PubMedSearchResult

expect suspend fun validatePubMedApiKey(apiKey: String): PubMedKeyValidationResult

expect fun cancelActivePubMedQuery()

expect fun cancelActiveInference()

expect fun closeInferenceEngine()

expect suspend fun analyzeSystemHardware(): SystemHardwareInfo

expect fun refreshAvailableRamBytes(): Long?
