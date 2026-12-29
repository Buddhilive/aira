package com.buddhilive.aira

import com.buddhilive.aira.audio.AmbientAudioManager
import com.buddhilive.aira.data.AiraDatabase
import com.buddhilive.aira.data.PatientFileStorage
import com.buddhilive.aira.inference.PatientToolRegistration
import com.buddhilive.aira.model.AmbientNote
import com.buddhilive.aira.model.AppSettings
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.AttachmentKind
import com.buddhilive.aira.model.AttachmentPickResult
import com.buddhilive.aira.model.AudioInputDevice
import com.buddhilive.aira.model.Conversation
import com.buddhilive.aira.model.MAX_ATTACHMENTS_PER_MESSAGE
import com.buddhilive.aira.model.MAX_AUDIO_DURATION_SECONDS
import com.buddhilive.aira.model.MAX_AUDIO_FILE_BYTES
import com.buddhilive.aira.model.MAX_AUDIO_PER_MESSAGE
import com.buddhilive.aira.model.MAX_IMAGES_PER_MESSAGE
import com.buddhilive.aira.model.MAX_IMAGE_FILE_BYTES
import com.buddhilive.aira.model.MedicalRecord
import com.buddhilive.aira.model.NoteTemplate
import com.buddhilive.aira.model.PagedResult
import com.buddhilive.aira.model.Patient
import com.buddhilive.aira.model.PersistedAppState
import com.buddhilive.aira.model.PubMedKeyValidationResult
import com.buddhilive.aira.model.PubMedSearchResult
import com.buddhilive.aira.model.RecordCategory
import com.buddhilive.aira.model.RecordScanPickResult
import com.buddhilive.aira.model.RecordSourceFile
import com.buddhilive.aira.model.SUPPORTED_AUDIO_EXTENSIONS
import com.buddhilive.aira.model.SUPPORTED_IMAGE_EXTENSIONS
import com.buddhilive.aira.model.formatBytes
import com.buddhilive.aira.pubmed.PubMedClient
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import javax.imageio.ImageIO
import javax.sound.sampled.AudioSystem

private class JvmPlatform : Platform {
    override val name: String = System.getProperty("os.name") ?: "Unknown OS"
    override val osVersion: String = System.getProperty("os.version") ?: "Unknown"
    override val architecture: String = System.getProperty("os.arch") ?: "Unknown"
    override val runtimeVersion: String = System.getProperty("java.version") ?: "Unknown"
}

actual fun getPlatform(): Platform = JvmPlatform()

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

private fun attachmentsRootDir(): File {
    val home = System.getProperty("user.home") ?: "."
    return File(File(home, ".aira"), "attachments")
}

private fun mimeTypeForExtension(ext: String): String = when (ext) {
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "wav" -> "audio/wav"
    "mp3" -> "audio/mpeg"
    else -> "application/octet-stream"
}

private fun readImageDimensions(file: File): Pair<Int, Int>? = runCatching {
    ImageIO.createImageInputStream(file).use { stream ->
        val readers = ImageIO.getImageReaders(stream)
        if (!readers.hasNext()) return@runCatching null
        val reader = readers.next()
        try {
            reader.input = stream
            val w = reader.getWidth(0)
            val h = reader.getHeight(0)
            if (w > 0 && h > 0) w to h else null
        } finally {
            reader.dispose()
        }
    }
}.getOrNull()

private fun readAudioDurationSeconds(file: File, ext: String): Double? {
    if (ext != "wav") return null
    return runCatching {
        AudioSystem.getAudioInputStream(file).use { ais ->
            val frameLength = ais.frameLength
            val frameRate = ais.format.frameRate
            if (frameLength > 0 && frameRate > 0f) {
                frameLength.toDouble() / frameRate.toDouble()
            } else {
                null
            }
        }
    }.getOrNull()
}

actual fun pickAttachments(existing: List<AttachedFile>): AttachmentPickResult {
    val dialog = FileDialog(null as Frame?, "Attach Images or Audio", FileDialog.LOAD).apply {
        isMultipleMode = true
        filenameFilter = FilenameFilter { _, name ->
            val ext = name.substringAfterLast('.', "").lowercase()
            ext in SUPPORTED_IMAGE_EXTENSIONS || ext in SUPPORTED_AUDIO_EXTENSIONS
        }
        isVisible = true
    }
    val files = dialog.files ?: return AttachmentPickResult()

    val accepted = mutableListOf<AttachedFile>()
    val rejected = mutableListOf<String>()

    var imageCount = existing.count { it.kind == AttachmentKind.IMAGE }
    var audioCount = existing.count { it.kind == AttachmentKind.AUDIO }
    var totalCount = existing.size

    for (file in files) {
        if (!file.exists() || !file.isFile || file.name.isBlank()) continue
        val ext = file.extension.lowercase()
        val size = file.length()

        if (totalCount >= MAX_ATTACHMENTS_PER_MESSAGE) {
            rejected += "${file.name}: maximum of $MAX_ATTACHMENTS_PER_MESSAGE attachments per message."
            continue
        }

        when {
            ext in SUPPORTED_IMAGE_EXTENSIONS -> {
                if (imageCount >= MAX_IMAGES_PER_MESSAGE) {
                    rejected += "${file.name}: maximum of $MAX_IMAGES_PER_MESSAGE images per message."
                    continue
                }
                if (size > MAX_IMAGE_FILE_BYTES) {
                    rejected += "${file.name}: image exceeds ${formatBytes(MAX_IMAGE_FILE_BYTES)} limit (${formatBytes(size)})."
                    continue
                }
                val dims = readImageDimensions(file)
                accepted += AttachedFile(
                    id = UUID.randomUUID().toString(),
                    name = file.name,
                    sizeBytes = size,
                    kind = AttachmentKind.IMAGE,
                    mimeType = mimeTypeForExtension(ext),
                    localPath = file.absolutePath,
                    widthPx = dims?.first,
                    heightPx = dims?.second,
                )
                imageCount++
                totalCount++
            }

            ext in SUPPORTED_AUDIO_EXTENSIONS -> {
                if (audioCount >= MAX_AUDIO_PER_MESSAGE) {
                    rejected += "${file.name}: maximum of $MAX_AUDIO_PER_MESSAGE audio clip per message."
                    continue
                }
                if (size > MAX_AUDIO_FILE_BYTES) {
                    rejected += "${file.name}: audio exceeds ${formatBytes(MAX_AUDIO_FILE_BYTES)} limit (${formatBytes(size)})."
                    continue
                }
                val duration = readAudioDurationSeconds(file, ext)
                if (duration != null && duration > MAX_AUDIO_DURATION_SECONDS) {
                    rejected += "${file.name}: audio is ${duration.toInt()}s (max ${MAX_AUDIO_DURATION_SECONDS.toInt()}s for MedGemma 2)."
                    continue
                }
                accepted += AttachedFile(
                    id = UUID.randomUUID().toString(),
                    name = file.name,
                    sizeBytes = size,
                    kind = AttachmentKind.AUDIO,
                    mimeType = mimeTypeForExtension(ext),
                    localPath = file.absolutePath,
                    durationSeconds = duration,
                )
                audioCount++
                totalCount++
            }

            else -> {
                rejected += "${file.name}: unsupported format. Allowed: PNG, JPEG, WebP, WAV, MP3."
            }
        }
    }

    return AttachmentPickResult(accepted = accepted, rejectedMessages = rejected)
}

actual fun copyAttachmentsToConversation(
    conversationId: String,
    attachments: List<AttachedFile>,
): List<AttachedFile> {
    if (attachments.isEmpty()) return emptyList()
    val targetDir = File(attachmentsRootDir(), conversationId)
    if (!targetDir.exists()) {
        targetDir.mkdirs()
    }
    return attachments.map { att ->
        val src = File(att.localPath)
        if (!src.exists() || !src.isFile) return@map att
        val safeName = att.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dest = File(targetDir, "${att.id}_$safeName")
        runCatching {
            Files.copy(src.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            att.copy(localPath = dest.absolutePath, sizeBytes = dest.length())
        }.getOrDefault(att)
    }
}

actual fun deleteConversationAttachments(conversationId: String) {
    val dir = File(attachmentsRootDir(), conversationId)
    if (dir.exists()) {
        runCatching { dir.deleteRecursively() }
    }
}

actual fun deleteAllConversationAttachments() {
    val root = attachmentsRootDir()
    if (root.exists()) {
        runCatching { root.deleteRecursively() }
    }
}

actual fun attachmentFileExists(path: String): Boolean {
    if (path.isBlank()) return false
    val f = File(path)
    return f.exists() && f.isFile
}

actual fun loadPersistedState(): PersistedAppState? = AiraDatabase.load()

actual fun saveSettingsAndUi(settings: AppSettings, sidebarCollapsed: Boolean) {
    AiraDatabase.saveSettingsAndUi(settings, sidebarCollapsed)
}

actual fun upsertConversation(conversation: Conversation) {
    AiraDatabase.upsertConversation(conversation)
}

actual fun deleteConversationById(conversationId: String) {
    AiraDatabase.deleteConversation(conversationId)
}

actual fun clearAllConversations() {
    AiraDatabase.clearAllConversations()
}

actual fun openExternalUrl(url: String) {
    runCatching {
        if (Desktop.isDesktopSupported()) {
            val desktop = Desktop.getDesktop()
            if (desktop.isSupported(Desktop.Action.BROWSE)) {
                desktop.browse(URI(url))
            }
        }
    }
}

actual suspend fun searchPubMed(
    query: String,
    apiKey: String,
    maxResults: Int,
): PubMedSearchResult = PubMedClient.searchAndFetch(query, apiKey, maxResults)

actual suspend fun validatePubMedApiKey(apiKey: String): PubMedKeyValidationResult =
    PubMedClient.validateApiKey(apiKey)

// Ambient Scriber — Persistence
actual fun listAmbientTemplates(query: String, page: Int, pageSize: Int): PagedResult<NoteTemplate> =
    AiraDatabase.listAmbientTemplates(query, page, pageSize)

actual fun upsertAmbientTemplate(template: NoteTemplate) {
    AiraDatabase.upsertAmbientTemplate(template)
}

actual fun deleteAmbientTemplate(templateId: String) {
    AiraDatabase.deleteAmbientTemplate(templateId)
}

actual fun listAmbientNotes(query: String, page: Int, pageSize: Int): PagedResult<AmbientNote> =
    AiraDatabase.listAmbientNotes(query, page, pageSize)

actual fun getAmbientNote(noteId: String): AmbientNote? =
    AiraDatabase.getAmbientNote(noteId)

actual fun upsertAmbientNote(note: AmbientNote) {
    AiraDatabase.upsertAmbientNote(note)
}

actual fun deleteAmbientNote(noteId: String) {
    AiraDatabase.deleteAmbientNote(noteId)
}

// Ambient Scriber — Audio Recording & Playback
actual fun listAudioInputDevices(): List<AudioInputDevice> =
    AmbientAudioManager.listInputDevices()

actual fun startAudioRecording(deviceId: String?): Result<String> =
    AmbientAudioManager.startRecording(deviceId)

actual fun pauseAudioRecording() = AmbientAudioManager.pauseRecording()

actual fun resumeAudioRecording() = AmbientAudioManager.resumeRecording()

actual fun stopAudioRecording(): Pair<String, Double>? = AmbientAudioManager.stopRecording()

actual fun discardAudioRecording() {
    AmbientAudioManager.discardRecording()
}

actual fun getAudioRecordingAmplitude(): Float = AmbientAudioManager.getAmplitude()

actual fun copyAudioToAmbientStorage(noteId: String, tempWavPath: String): String? =
    AmbientAudioManager.copyToStorage(noteId, tempWavPath)

actual fun deleteAmbientAudioFile(path: String) = AmbientAudioManager.deleteFile(path)

actual fun ambientAudioExists(path: String): Boolean = AmbientAudioManager.exists(path)

actual fun playAmbientAudio(path: String, onFinished: () -> Unit): Result<Unit> =
    AmbientAudioManager.playAudio(path, onFinished)

actual fun stopAmbientAudioPlayback() = AmbientAudioManager.stopPlayback()

// Ambient Scriber — Chunking
actual suspend fun splitWavIntoChunks(wavPath: String, maxChunkSeconds: Double): List<String> =
    AmbientAudioManager.splitWavIntoChunks(wavPath, maxChunkSeconds)

actual fun cleanupTempAudioFiles(paths: List<String>) =
    AmbientAudioManager.cleanupTempFiles(paths)

// Utilities
actual fun copyTextToClipboard(text: String) {
    runCatching {
        val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
        val selection = java.awt.datatransfer.StringSelection(text)
        clipboard.setContents(selection, selection)
    }
}

actual fun currentDateIso(): String = java.time.LocalDate.now().toString()

// Patient Records — Persistence
actual fun listPatients(query: String, page: Int, pageSize: Int): PagedResult<Patient> =
    AiraDatabase.listPatients(query, page, pageSize)

actual fun searchPatientsQuick(query: String, limit: Int): List<Patient> =
    AiraDatabase.searchPatientsQuick(query, limit)

actual fun getPatient(patientId: String): Patient? =
    AiraDatabase.getPatient(patientId)

actual fun upsertPatient(patient: Patient) {
    AiraDatabase.upsertPatient(patient)
}

actual fun deletePatientAndCleanup(patientId: String) {
    AiraDatabase.deletePatient(patientId)
    PatientFileStorage.deletePatientFiles(patientId)
}

actual fun listMedicalRecords(
    patientId: String,
    categoryFilter: RecordCategory?,
    includePending: Boolean,
): List<MedicalRecord> = AiraDatabase.listMedicalRecords(patientId, categoryFilter, includePending)

actual fun getMedicalRecord(recordId: String): MedicalRecord? =
    AiraDatabase.getMedicalRecord(recordId)

actual fun upsertMedicalRecord(record: MedicalRecord) {
    AiraDatabase.upsertMedicalRecord(record)
}

actual fun deleteMedicalRecordAndCleanup(patientId: String, recordId: String) {
    AiraDatabase.deleteMedicalRecord(recordId)
    PatientFileStorage.deleteRecordFiles(patientId, recordId)
}

actual fun listAmbientNotesForPatient(patientId: String): List<AmbientNote> =
    AiraDatabase.listAmbientNotesForPatient(patientId)

actual fun linkAmbientNoteToPatient(noteId: String, patientId: String?) {
    AiraDatabase.linkAmbientNoteToPatient(noteId, patientId)
}

// Patient Records — Scan/PDF Files
actual fun pickRecordScanFiles(): RecordScanPickResult =
    PatientFileStorage.pickRecordScanFiles()

actual suspend fun importRecordScanFiles(
    patientId: String,
    recordId: String,
    sourcePaths: List<String>,
): List<RecordSourceFile> = PatientFileStorage.importRecordScanFiles(patientId, recordId, sourcePaths)

// Patient Records — Chat Tool Registration
actual fun registerPatientRecordTools() {
    PatientToolRegistration.ensureRegistered()
}
