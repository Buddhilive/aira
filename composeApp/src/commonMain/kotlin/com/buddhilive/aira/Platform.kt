package com.buddhilive.aira

import com.buddhilive.aira.model.AmbientNote
import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.AttachmentPickResult
import com.buddhilive.aira.model.AudioInputDevice
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.DownloadProgressSnapshot
import com.buddhilive.aira.model.EngineInitResult
import com.buddhilive.aira.model.GenerationRequest
import com.buddhilive.aira.model.InferenceConfigSnapshot
import com.buddhilive.aira.model.LocalModelState
import com.buddhilive.aira.model.MedicalRecord
import com.buddhilive.aira.model.ModelDownloadResult
import com.buddhilive.aira.model.NoteTemplate
import com.buddhilive.aira.model.PagedResult
import com.buddhilive.aira.model.Patient
import com.buddhilive.aira.model.PersistedAppState
import com.buddhilive.aira.model.PubMedKeyValidationResult
import com.buddhilive.aira.model.PubMedSearchResult
import com.buddhilive.aira.model.RecordCategory
import com.buddhilive.aira.model.RecordScanPickResult
import com.buddhilive.aira.model.RecordSourceFile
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

// Ambient Scriber — Persistence
expect fun listAmbientTemplates(query: String, page: Int, pageSize: Int): PagedResult<NoteTemplate>
expect fun upsertAmbientTemplate(template: NoteTemplate)
expect fun deleteAmbientTemplate(templateId: String)

expect fun listAmbientNotes(query: String, page: Int, pageSize: Int): PagedResult<AmbientNote>
expect fun getAmbientNote(noteId: String): AmbientNote?
expect fun upsertAmbientNote(note: AmbientNote)
expect fun deleteAmbientNote(noteId: String)

// Ambient Scriber — Audio Recording & Playback
expect fun listAudioInputDevices(): List<AudioInputDevice>
expect fun startAudioRecording(deviceId: String?): Result<String>
expect fun pauseAudioRecording()
expect fun resumeAudioRecording()
expect fun stopAudioRecording(): Pair<String, Double>?
expect fun discardAudioRecording()
expect fun getAudioRecordingAmplitude(): Float
expect fun copyAudioToAmbientStorage(noteId: String, tempWavPath: String): String?
expect fun deleteAmbientAudioFile(path: String)
expect fun ambientAudioExists(path: String): Boolean
expect fun playAmbientAudio(path: String, onFinished: () -> Unit): Result<Unit>
expect fun stopAmbientAudioPlayback()

// Ambient Scriber — Chunking & Inference
expect suspend fun splitWavIntoChunks(wavPath: String, maxChunkSeconds: Double): List<String>
expect fun cleanupTempAudioFiles(paths: List<String>)
expect suspend fun transcribeAudioChunk(wavPath: String, prompt: String): String
expect fun cancelActiveTranscription()
expect suspend fun generateStructuredAmbientNote(systemPrompt: String, prompt: String): String
expect fun cancelActiveAmbientGeneration()

// Utilities
expect fun copyTextToClipboard(text: String)
expect fun currentDateIso(): String

// Patient Records — Persistence
expect fun listPatients(query: String, page: Int, pageSize: Int): PagedResult<Patient>
expect fun searchPatientsQuick(query: String, limit: Int = 20): List<Patient>
expect fun getPatient(patientId: String): Patient?
expect fun upsertPatient(patient: Patient)
expect fun deletePatientAndCleanup(patientId: String)

expect fun listMedicalRecords(
    patientId: String,
    categoryFilter: RecordCategory? = null,
    includePending: Boolean = true,
): List<MedicalRecord>
expect fun getMedicalRecord(recordId: String): MedicalRecord?
expect fun upsertMedicalRecord(record: MedicalRecord)
expect fun deleteMedicalRecordAndCleanup(patientId: String, recordId: String)

expect fun listAmbientNotesForPatient(patientId: String): List<AmbientNote>
expect fun linkAmbientNoteToPatient(noteId: String, patientId: String?)

// Patient Records — Scan/PDF Files & Extraction
expect fun pickRecordScanFiles(): RecordScanPickResult
expect suspend fun importRecordScanFiles(
    patientId: String,
    recordId: String,
    sourcePaths: List<String>,
): List<RecordSourceFile>
expect suspend fun extractRecordBatchWithMedGemma(
    imagePaths: List<String>,
    systemPrompt: String,
    prompt: String,
): String
expect fun cancelActiveRecordExtraction()

// Patient Records — Chat Tool Registration
expect fun registerPatientRecordTools()
