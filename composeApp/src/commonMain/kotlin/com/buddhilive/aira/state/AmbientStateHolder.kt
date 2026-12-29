package com.buddhilive.aira.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.buddhilive.aira.ambientAudioExists
import com.buddhilive.aira.cancelActiveAmbientGeneration
import com.buddhilive.aira.cancelActiveTranscription
import com.buddhilive.aira.cleanupTempAudioFiles
import com.buddhilive.aira.copyAudioToAmbientStorage
import com.buddhilive.aira.copyTextToClipboard
import com.buddhilive.aira.currentDateIso
import com.buddhilive.aira.currentTimeMillis
import com.buddhilive.aira.deleteAmbientAudioFile
import com.buddhilive.aira.deleteAmbientNote
import com.buddhilive.aira.deleteAmbientTemplate
import com.buddhilive.aira.discardAudioRecording
import com.buddhilive.aira.generateStructuredAmbientNote
import com.buddhilive.aira.getAudioRecordingAmplitude
import com.buddhilive.aira.listAmbientNotes
import com.buddhilive.aira.listAmbientTemplates
import com.buddhilive.aira.listAudioInputDevices
import com.buddhilive.aira.model.AMBIENT_MAX_CHUNK_SECONDS
import com.buddhilive.aira.model.AMBIENT_NOTE_SYSTEM_PROMPT
import com.buddhilive.aira.model.AMBIENT_PAGE_SIZE
import com.buddhilive.aira.model.AMBIENT_TRANSCRIBE_PROMPT
import com.buddhilive.aira.model.AmbientBgStage
import com.buddhilive.aira.model.AmbientNote
import com.buddhilive.aira.model.AmbientSessionPhase
import com.buddhilive.aira.model.AudioInputDevice
import com.buddhilive.aira.model.BUILT_IN_SOAP_TEMPLATE_ID
import com.buddhilive.aira.model.ChecklistEntry
import com.buddhilive.aira.model.KeyValueEntry
import com.buddhilive.aira.model.NoteSectionValue
import com.buddhilive.aira.model.NoteTemplate
import com.buddhilive.aira.model.PagedResult
import com.buddhilive.aira.model.Patient
import com.buddhilive.aira.model.PatientInfo
import com.buddhilive.aira.model.TemplateFieldType
import com.buddhilive.aira.model.TemplateSection
import com.buddhilive.aira.model.buildAmbientGenerationPrompt
import com.buddhilive.aira.model.buildTemplateJsonSchema
import com.buddhilive.aira.model.formatAmbientNoteAsMarkdown
import com.buddhilive.aira.model.parseGeneratedNoteJson
import com.buddhilive.aira.pauseAudioRecording
import com.buddhilive.aira.playAmbientAudio
import com.buddhilive.aira.resumeAudioRecording
import com.buddhilive.aira.splitWavIntoChunks
import com.buddhilive.aira.startAudioRecording
import com.buddhilive.aira.stopAmbientAudioPlayback
import com.buddhilive.aira.stopAudioRecording
import com.buddhilive.aira.transcribeAudioChunk
import com.buddhilive.aira.upsertAmbientNote
import com.buddhilive.aira.upsertAmbientTemplate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AmbientStateHolder(
    private val scope: CoroutineScope,
    private val isModelReadyProvider: () -> Boolean,
    private val isEngineBusyInChatProvider: () -> Boolean,
    private val retainAudioProvider: () -> Boolean,
    private val ensureEngineReadyAction: () -> Unit,
) {
    // Notes list pagination & search
    var notesPage by mutableStateOf(PagedResult<AmbientNote>(pageSize = AMBIENT_PAGE_SIZE))
        private set
    var notesSearchQuery by mutableStateOf("")
        private set

    // Templates list pagination & search
    var templatesPage by mutableStateOf(PagedResult<NoteTemplate>(pageSize = AMBIENT_PAGE_SIZE))
        private set
    var templatesSearchQuery by mutableStateOf("")
        private set

    // Template selector inside Ambient flow
    var selectorTemplates by mutableStateOf<List<NoteTemplate>>(emptyList())
        private set
    var selectorSearchQuery by mutableStateOf("")
        private set

    // Session & background pipeline state
    var sessionPhase by mutableStateOf(AmbientSessionPhase.IDLE)
        private set
    var bgStage by mutableStateOf(AmbientBgStage.IDLE)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var toastMessage by mutableStateOf<String?>(null)
        private set

    // Recorder state
    var inputDevices by mutableStateOf<List<AudioInputDevice>>(emptyList())
        private set
    var selectedDeviceId by mutableStateOf<String?>(null)
        private set
    var isRecordingPaused by mutableStateOf(false)
        private set
    var elapsedSeconds by mutableLongStateOf(0L)
        private set
    var currentAmplitude by mutableFloatStateOf(0f)
        private set
    var waveformSamples by mutableStateOf<List<Float>>(List(32) { 0f })
        private set

    // Transcription & generation progress
    var tempRecordedWavPath by mutableStateOf<String?>(null)
        private set
    var recordedDurationSeconds by mutableDoubleStateOf(0.0)
        private set
    var chunkCount by mutableIntStateOf(0)
        private set
    var currentChunkIndex by mutableIntStateOf(0)
        private set
    var transcriptText by mutableStateOf("")
        private set
    var isTranscriptReady by mutableStateOf(false)
        private set
    var selectedTemplate by mutableStateOf<NoteTemplate?>(null)
        private set

    // Active note review/view/edit
    var activeNote by mutableStateOf<AmbientNote?>(null)
        private set
    var isEditingNote by mutableStateOf(false)
        private set
    var isPlayingAudio by mutableStateOf(false)
        private set
    var showRegeneratePicker by mutableStateOf(false)
        private set
    var isSavedNote by mutableStateOf(false)
        private set

    // Template designer state
    var isDesigningTemplate by mutableStateOf(false)
        private set
    var editingTemplate by mutableStateOf<NoteTemplate?>(null)
        private set

    private var timerJob: Job? = null
    private var transcriptionJob: Job? = null
    private var generationJob: Job? = null
    private var toastJob: Job? = null
    private var idCounter = 1L

    val isUsingEngine: Boolean
        get() = bgStage == AmbientBgStage.TRANSCRIBING || bgStage == AmbientBgStage.GENERATING

    val hasActiveSession: Boolean
        get() = sessionPhase != AmbientSessionPhase.IDLE

    val statusPillLabel: String?
        get() = when (bgStage) {
            AmbientBgStage.IDLE -> if (sessionPhase == AmbientSessionPhase.RECORDING) {
                "Recording ${formatElapsed(elapsedSeconds)}"
            } else {
                null
            }
            AmbientBgStage.TRANSCRIBING -> if (chunkCount > 0) {
                "Transcribing $currentChunkIndex/$chunkCount…"
            } else {
                "Transcribing…"
            }
            AmbientBgStage.WAITING_FOR_TEMPLATE -> "Select Template"
            AmbientBgStage.GENERATING -> "Generating Note…"
            AmbientBgStage.READY -> "Note Ready"
            AmbientBgStage.ERROR -> "Ambient Error"
        }

    init {
        refreshNotes()
        refreshTemplates()
    }

    private fun nextId(prefix: String): String {
        idCounter++
        return "$prefix-${currentTimeMillis()}-$idCounter"
    }

    private fun showToast(message: String) {
        toastMessage = message
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(2800)
            toastMessage = null
        }
    }

    // ---- Notes Pagination & Search ----

    fun refreshNotes(page: Int = notesPage.page) {
        notesPage = listAmbientNotes(notesSearchQuery, page, AMBIENT_PAGE_SIZE)
    }

    fun updateNotesSearch(query: String) {
        notesSearchQuery = query
        refreshNotes(page = 0)
    }

    fun setNotesPageIndex(page: Int) {
        refreshNotes(page = page.coerceIn(0, (notesPage.totalPages - 1).coerceAtLeast(0)))
    }

    // ---- Templates Pagination & Search ----

    fun refreshTemplates(page: Int = templatesPage.page) {
        templatesPage = listAmbientTemplates(templatesSearchQuery, page, AMBIENT_PAGE_SIZE)
        refreshSelectorTemplates()
    }

    fun updateTemplatesSearch(query: String) {
        templatesSearchQuery = query
        refreshTemplates(page = 0)
    }

    fun setTemplatesPageIndex(page: Int) {
        refreshTemplates(page = page.coerceIn(0, (templatesPage.totalPages - 1).coerceAtLeast(0)))
    }

    fun updateSelectorSearch(query: String) {
        selectorSearchQuery = query
        refreshSelectorTemplates()
    }

    fun refreshSelectorTemplates() {
        selectorTemplates = listAmbientTemplates(selectorSearchQuery, 0, 50).items
    }

    // ---- Recording Flow ----

    fun openNewSession() {
        errorMessage = null
        if (!isModelReadyProvider()) {
            errorMessage = "Please download MedGemma 2 in Settings before starting an Ambient session."
            return
        }
        if (isEngineBusyInChatProvider()) {
            errorMessage = "MedGemma 2 is currently answering a Chat message. Wait for it to finish first."
            return
        }
        stopAudioPlaybackIfNeeded()
        refreshAudioDevices()
        elapsedSeconds = 0L
        currentAmplitude = 0f
        waveformSamples = List(32) { 0f }
        isRecordingPaused = false
        transcriptText = ""
        isTranscriptReady = false
        chunkCount = 0
        currentChunkIndex = 0
        selectedTemplate = null
        activeNote = null
        isEditingNote = false
        isSavedNote = false
        tempRecordedWavPath = null
        recordedDurationSeconds = 0.0
        bgStage = AmbientBgStage.IDLE
        sessionPhase = AmbientSessionPhase.RECORDING
        startRecordingNow()
    }

    fun refreshAudioDevices() {
        val devices = listAudioInputDevices()
        inputDevices = devices
        if (selectedDeviceId == null || devices.none { it.id == selectedDeviceId }) {
            selectedDeviceId = devices.firstOrNull()?.id
        }
    }

    fun selectAudioDevice(deviceId: String) {
        if (selectedDeviceId == deviceId) return
        selectedDeviceId = deviceId
        if (sessionPhase == AmbientSessionPhase.RECORDING) {
            discardAudioRecording()
            timerJob?.cancel()
            elapsedSeconds = 0L
            startRecordingNow()
        }
    }

    private fun startRecordingNow() {
        val result = startAudioRecording(selectedDeviceId)
        if (result.isFailure) {
            errorMessage = result.exceptionOrNull()?.message ?: "Could not access microphone."
            sessionPhase = AmbientSessionPhase.IDLE
            return
        }
        tempRecordedWavPath = result.getOrNull()
        isRecordingPaused = false
        timerJob?.cancel()
        timerJob = scope.launch {
            var tickMs = 0L
            while (sessionPhase == AmbientSessionPhase.RECORDING) {
                delay(100)
                if (!isRecordingPaused) {
                    tickMs += 100
                    elapsedSeconds = tickMs / 1000L
                    val amp = getAudioRecordingAmplitude()
                    currentAmplitude = amp
                    waveformSamples = (waveformSamples.drop(1) + amp)
                } else {
                    currentAmplitude = 0f
                }
            }
        }
    }

    fun togglePauseRecording() {
        if (sessionPhase != AmbientSessionPhase.RECORDING) return
        if (isRecordingPaused) {
            resumeAudioRecording()
            isRecordingPaused = false
        } else {
            pauseAudioRecording()
            isRecordingPaused = true
        }
    }

    fun discardCurrentRecording() {
        timerJob?.cancel()
        discardAudioRecording()
        cancelPipelineJobs()
        tempRecordedWavPath = null
        recordedDurationSeconds = 0.0
        elapsedSeconds = 0L
        currentAmplitude = 0f
        waveformSamples = List(32) { 0f }
        bgStage = AmbientBgStage.IDLE
        sessionPhase = AmbientSessionPhase.IDLE
        statusMessage = null
        errorMessage = null
    }

    fun finishRecordingAndTranscribe() {
        if (sessionPhase != AmbientSessionPhase.RECORDING) return
        timerJob?.cancel()
        val stopped = stopAudioRecording()
        if (stopped == null) {
            errorMessage = "No audio was captured. Please try recording again."
            sessionPhase = AmbientSessionPhase.IDLE
            return
        }
        val (wavPath, durationSec) = stopped
        tempRecordedWavPath = wavPath
        recordedDurationSeconds = durationSec
        transcriptText = ""
        isTranscriptReady = false
        errorMessage = null
        selectorSearchQuery = ""
        refreshSelectorTemplates()
        sessionPhase = AmbientSessionPhase.TEMPLATE_SELECT
        bgStage = AmbientBgStage.TRANSCRIBING
        statusMessage = "Preparing audio chunks…"

        ensureEngineReadyAction()
        startBackgroundTranscription(wavPath)
    }

    private fun startBackgroundTranscription(wavPath: String) {
        transcriptionJob?.cancel()
        transcriptionJob = scope.launch {
            val chunkPaths = mutableListOf<String>()
            try {
                val chunks = splitWavIntoChunks(wavPath, AMBIENT_MAX_CHUNK_SECONDS)
                if (chunks.isEmpty()) {
                    throw IllegalStateException("Audio file could not be split into transcribable chunks.")
                }
                chunks.filter { it != wavPath }.forEach { chunkPaths += it }
                chunkCount = chunks.size
                currentChunkIndex = 0
                val collected = mutableListOf<String>()

                for ((index, chunkPath) in chunks.withIndex()) {
                    currentChunkIndex = index + 1
                    statusMessage = "Transcribing audio chunk ${index + 1} of ${chunks.size}…"
                    val text = transcribeAudioChunk(chunkPath, AMBIENT_TRANSCRIBE_PROMPT)
                    if (text.isNotBlank()) {
                        collected += text.trim()
                        transcriptText = collected.joinToString("\n\n")
                    }
                }

                isTranscriptReady = true
                if (selectedTemplate != null) {
                    launchNoteGeneration(selectedTemplate!!)
                } else {
                    bgStage = AmbientBgStage.WAITING_FOR_TEMPLATE
                    statusMessage = "Transcription complete — select a template to generate your note."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                bgStage = AmbientBgStage.ERROR
                errorMessage = "Transcription failed: ${t.message ?: "unknown error"}"
                statusMessage = null
            } finally {
                cleanupTempAudioFiles(chunkPaths)
            }
        }
    }

    fun selectTemplateForSession(template: NoteTemplate) {
        selectedTemplate = template
        errorMessage = null
        sessionPhase = AmbientSessionPhase.GENERATING
        if (isTranscriptReady) {
            launchNoteGeneration(template)
        } else if (bgStage == AmbientBgStage.ERROR) {
            // Allow retrying generation only if we already have partial transcript
            if (transcriptText.isNotBlank()) {
                isTranscriptReady = true
                launchNoteGeneration(template)
            }
        } else {
            bgStage = AmbientBgStage.TRANSCRIBING
            statusMessage = "Waiting for background transcription to finish…"
        }
    }

    private fun launchNoteGeneration(template: NoteTemplate) {
        generationJob?.cancel()
        bgStage = AmbientBgStage.GENERATING
        statusMessage = "Generating structured ${template.name}…"
        errorMessage = null

        generationJob = scope.launch {
            try {
                val today = currentDateIso()
                val prompt = buildAmbientGenerationPrompt(template, transcriptText, today)
                val rawFirst = generateStructuredAmbientNote(AMBIENT_NOTE_SYSTEM_PROMPT, prompt)
                var parsed = parseGeneratedNoteJson(rawFirst, template, today)

                if (parsed.isFailure) {
                    statusMessage = "Refining structured JSON format…"
                    val repairPrompt = buildString {
                        append("Your previous output was not valid JSON matching the schema.\n")
                        append("Fix it and return ONLY a valid JSON object matching the schema below.\n\n")
                        append("SCHEMA:\n").append(template.schemaJson).append("\n\n")
                        append("PREVIOUS OUTPUT:\n").append(rawFirst).append("\n\n")
                        append("ORIGINAL TRANSCRIPT:\n").append(transcriptText)
                    }
                    val rawRetry = generateStructuredAmbientNote(AMBIENT_NOTE_SYSTEM_PROMPT, repairPrompt)
                    parsed = parseGeneratedNoteJson(rawRetry, template, today)
                }

                val now = currentTimeMillis()
                val noteId = activeNote?.id?.takeIf { isSavedNote } ?: nextId("note")
                val existingAudio = activeNote?.audioFilePath
                val createdAt = activeNote?.createdAtMs?.takeIf { isSavedNote } ?: now

                val output = parsed.getOrElse {
                    // Graceful fallback: keep raw transcript inside first section so nothing is lost
                    val fallbackSections = template.sections.mapIndexed { idx, s ->
                        NoteSectionValue(
                            sectionId = s.id,
                            title = s.title,
                            fieldType = s.fieldType,
                            textValue = if (idx == 0 && s.fieldType == TemplateFieldType.PARAGRAPH) transcriptText else "",
                        )
                    }
                    com.buddhilive.aira.model.AmbientParsedOutput(
                        title = "${template.name} — $today",
                        patientInfo = PatientInfo(encounterDate = today),
                        sections = fallbackSections,
                    ).also {
                        errorMessage = "Structured JSON parsing needed fallback. Your full transcript is preserved below."
                    }
                }

                activeNote = AmbientNote(
                    id = noteId,
                    title = output.title,
                    templateId = template.id,
                    templateName = template.name,
                    patientInfo = output.patientInfo,
                    sections = output.sections,
                    rawTranscript = transcriptText,
                    audioFilePath = existingAudio ?: tempRecordedWavPath,
                    audioDurationSeconds = recordedDurationSeconds,
                    createdAtMs = createdAt,
                    updatedAtMs = now,
                )
                isEditingNote = false
                bgStage = AmbientBgStage.READY
                statusMessage = null
                sessionPhase = AmbientSessionPhase.REVIEW
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                bgStage = AmbientBgStage.ERROR
                errorMessage = "Note generation failed: ${t.message ?: "unknown error"}"
                statusMessage = null
            }
        }
    }

    fun cancelActivePipeline() {
        cancelPipelineJobs()
        bgStage = AmbientBgStage.IDLE
        statusMessage = null
        if (sessionPhase == AmbientSessionPhase.TEMPLATE_SELECT || sessionPhase == AmbientSessionPhase.GENERATING) {
            tempRecordedWavPath?.let { deleteAmbientAudioFile(it) }
            tempRecordedWavPath = null
            sessionPhase = AmbientSessionPhase.IDLE
        }
    }

    private fun cancelPipelineJobs() {
        transcriptionJob?.cancel()
        generationJob?.cancel()
        cancelActiveTranscription()
        cancelActiveAmbientGeneration()
    }

    // ---- Note Review, Edit, Save, Saved Actions ----

    fun openSavedNote(note: AmbientNote) {
        stopAudioPlaybackIfNeeded()
        activeNote = note
        transcriptText = note.rawTranscript
        recordedDurationSeconds = note.audioDurationSeconds
        isTranscriptReady = note.rawTranscript.isNotBlank()
        isEditingNote = false
        isSavedNote = true
        errorMessage = null
        sessionPhase = AmbientSessionPhase.VIEW_SAVED
    }

    fun backToNotesList() {
        stopAudioPlaybackIfNeeded()
        if (!isSavedNote && sessionPhase == AmbientSessionPhase.REVIEW) {
            // Keep draft accessible or leave cleanly
            tempRecordedWavPath?.let { deleteAmbientAudioFile(it) }
            tempRecordedWavPath = null
        }
        isEditingNote = false
        errorMessage = null
        bgStage = if (bgStage == AmbientBgStage.READY || bgStage == AmbientBgStage.ERROR) AmbientBgStage.IDLE else bgStage
        sessionPhase = AmbientSessionPhase.IDLE
        refreshNotes()
    }

    fun enterEditMode() {
        isEditingNote = true
    }

    fun cancelEditMode() {
        if (isSavedNote) {
            val savedId = activeNote?.id ?: return
            val reloaded = com.buddhilive.aira.getAmbientNote(savedId)
            if (reloaded != null) {
                activeNote = reloaded
            }
        }
        isEditingNote = false
    }

    fun updateDraftTitle(title: String) {
        activeNote = activeNote?.copy(title = title)
    }

    fun updateDraftPatientInfo(patientInfo: PatientInfo) {
        activeNote = activeNote?.copy(patientInfo = patientInfo)
    }

    fun linkActiveNoteToPatient(patient: Patient?) {
        val current = activeNote ?: return
        val updatedInfo = if (patient != null) {
            current.patientInfo.copy(
                name = patient.fullName,
                ageOrDob = patient.dobOrAge.ifBlank { current.patientInfo.ageOrDob },
                sexGender = patient.sexGender.ifBlank { current.patientInfo.sexGender },
                patientId = patient.mrn.ifBlank { current.patientInfo.patientId },
            )
        } else {
            current.patientInfo
        }
        val updated = current.copy(
            patientId = patient?.id,
            patientInfo = updatedInfo,
            updatedAtMs = currentTimeMillis(),
        )
        activeNote = updated
        if (isSavedNote) {
            upsertAmbientNote(updated)
            refreshNotes()
        }
        showToast(if (patient != null) "Linked to ${patient.fullName}" else "Unlinked patient")
    }

    fun updateDraftSection(updated: NoteSectionValue) {
        val current = activeNote ?: return
        activeNote = current.copy(
            sections = current.sections.map { if (it.sectionId == updated.sectionId) updated else it },
        )
    }

    fun updateSectionText(sectionId: String, text: String) {
        val s = activeNote?.sections?.firstOrNull { it.sectionId == sectionId } ?: return
        updateDraftSection(s.copy(textValue = text))
    }

    fun updateSectionList(sectionId: String, items: List<String>) {
        val s = activeNote?.sections?.firstOrNull { it.sectionId == sectionId } ?: return
        updateDraftSection(s.copy(listItems = items))
    }

    fun updateSectionKv(sectionId: String, pairs: List<KeyValueEntry>) {
        val s = activeNote?.sections?.firstOrNull { it.sectionId == sectionId } ?: return
        updateDraftSection(s.copy(kvPairs = pairs))
    }

    fun updateSectionChecklist(sectionId: String, items: List<ChecklistEntry>) {
        val s = activeNote?.sections?.firstOrNull { it.sectionId == sectionId } ?: return
        updateDraftSection(s.copy(checklistItems = items))
    }

    fun saveActiveNote() {
        val note = activeNote ?: return
        val now = currentTimeMillis()
        val tempWav = tempRecordedWavPath
        val retainAudio = retainAudioProvider()

        val finalAudioPath: String? = when {
            isSavedNote -> note.audioFilePath
            tempWav != null && retainAudio -> {
                val copied = copyAudioToAmbientStorage(note.id, tempWav)
                deleteAmbientAudioFile(tempWav)
                copied
            }
            tempWav != null && !retainAudio -> {
                deleteAmbientAudioFile(tempWav)
                null
            }
            else -> note.audioFilePath
        }
        tempRecordedWavPath = null

        val toSave = note.copy(
            title = note.title.trim().ifBlank { "${note.templateName} — ${currentDateIso()}" },
            audioFilePath = finalAudioPath,
            updatedAtMs = now,
        )
        upsertAmbientNote(toSave)
        activeNote = toSave
        isSavedNote = true
        isEditingNote = false
        bgStage = AmbientBgStage.IDLE
        sessionPhase = AmbientSessionPhase.VIEW_SAVED
        refreshNotes(page = 0)
        showToast("Note saved")
    }

    fun deleteNoteById(noteId: String) {
        stopAudioPlaybackIfNeeded()
        val existing = com.buddhilive.aira.getAmbientNote(noteId)
        if (existing?.audioFilePath != null) {
            deleteAmbientAudioFile(existing.audioFilePath)
        }
        deleteAmbientNote(noteId)
        if (activeNote?.id == noteId) {
            activeNote = null
            sessionPhase = AmbientSessionPhase.IDLE
        }
        refreshNotes()
        showToast("Note deleted")
    }

    fun copyActiveNoteMarkdown() {
        val note = activeNote ?: return
        copyTextToClipboard(formatAmbientNoteAsMarkdown(note))
        showToast("Copied note as Markdown")
    }

    fun openRegenerateTemplatePicker() {
        refreshSelectorTemplates()
        showRegeneratePicker = true
    }

    fun dismissRegenerateTemplatePicker() {
        showRegeneratePicker = false
    }

    fun regenerateWithTemplate(template: NoteTemplate) {
        showRegeneratePicker = false
        val note = activeNote ?: return
        if (!isModelReadyProvider()) {
            errorMessage = "MedGemma 2 is not installed."
            return
        }
        if (isEngineBusyInChatProvider()) {
            errorMessage = "MedGemma 2 is busy in Chat. Try again once it finishes."
            return
        }
        transcriptText = note.rawTranscript
        isTranscriptReady = true
        selectedTemplate = template
        recordedDurationSeconds = note.audioDurationSeconds
        ensureEngineReadyAction()
        sessionPhase = AmbientSessionPhase.GENERATING
        launchNoteGeneration(template)
    }

    fun toggleAudioPlayback() {
        val path = activeNote?.audioFilePath ?: return
        if (isPlayingAudio) {
            stopAudioPlaybackIfNeeded()
            return
        }
        if (!ambientAudioExists(path)) {
            showToast("Audio file is no longer available")
            return
        }
        val res = playAmbientAudio(path) {
            scope.launch(Dispatchers.Main) {
                isPlayingAudio = false
            }
        }
        if (res.isSuccess) {
            isPlayingAudio = true
        } else {
            showToast("Could not play audio")
        }
    }

    private fun stopAudioPlaybackIfNeeded() {
        if (isPlayingAudio) {
            stopAmbientAudioPlayback()
            isPlayingAudio = false
        }
    }

    // ---- Template Designer ----

    fun startNewTemplate() {
        val defaultSection = TemplateSection(
            id = nextId("sec"),
            title = "Summary",
            instructions = "Concise clinical summary of the encounter.",
            fieldType = TemplateFieldType.PARAGRAPH,
            required = true,
        )
        editingTemplate = NoteTemplate(
            id = nextId("tpl"),
            name = "",
            description = "",
            sections = listOf(defaultSection),
            schemaJson = buildTemplateJsonSchema("New Template", "", listOf(defaultSection)),
            isBuiltIn = false,
            updatedAtMs = currentTimeMillis(),
        )
        isDesigningTemplate = true
    }

    fun editTemplate(template: NoteTemplate) {
        if (template.isBuiltIn) {
            duplicateTemplate(template)
            return
        }
        editingTemplate = template.copy(
            schemaJson = buildTemplateJsonSchema(template.name, template.description, template.sections),
        )
        isDesigningTemplate = true
    }

    fun duplicateTemplate(template: NoteTemplate) {
        val copiedSections = template.sections.map { it.copy(id = nextId("sec")) }
        val newName = "${template.name} Copy"
        val copy = NoteTemplate(
            id = nextId("tpl"),
            name = newName,
            description = template.description,
            sections = copiedSections,
            schemaJson = buildTemplateJsonSchema(newName, template.description, copiedSections),
            isBuiltIn = false,
            updatedAtMs = currentTimeMillis(),
        )
        upsertAmbientTemplate(copy)
        refreshTemplates(page = 0)
        editingTemplate = copy
        isDesigningTemplate = true
        showToast("Duplicated template")
    }

    fun deleteTemplateById(templateId: String) {
        if (templateId == BUILT_IN_SOAP_TEMPLATE_ID) return
        deleteAmbientTemplate(templateId)
        refreshTemplates()
        showToast("Template deleted")
    }

    fun closeTemplateDesigner() {
        isDesigningTemplate = false
        editingTemplate = null
    }

    fun updateTemplateDraft(transform: (NoteTemplate) -> NoteTemplate) {
        val current = editingTemplate ?: return
        val next = transform(current)
        editingTemplate = next.copy(
            schemaJson = buildTemplateJsonSchema(next.name, next.description, next.sections),
        )
    }

    fun addTemplateSection() {
        updateTemplateDraft { tpl ->
            val newSec = TemplateSection(
                id = nextId("sec"),
                title = "New Section",
                instructions = "",
                fieldType = TemplateFieldType.PARAGRAPH,
                required = false,
            )
            tpl.copy(sections = tpl.sections + newSec)
        }
    }

    fun updateTemplateSection(section: TemplateSection) {
        updateTemplateDraft { tpl ->
            tpl.copy(sections = tpl.sections.map { if (it.id == section.id) section else it })
        }
    }

    fun removeTemplateSection(sectionId: String) {
        updateTemplateDraft { tpl ->
            if (tpl.sections.size <= 1) tpl else tpl.copy(sections = tpl.sections.filterNot { it.id == sectionId })
        }
    }

    fun moveTemplateSection(sectionId: String, delta: Int) {
        updateTemplateDraft { tpl ->
            val idx = tpl.sections.indexOfFirst { it.id == sectionId }
            val target = idx + delta
            if (idx == -1 || target !in tpl.sections.indices) return@updateTemplateDraft tpl
            val mutable = tpl.sections.toMutableList()
            val item = mutable.removeAt(idx)
            mutable.add(target, item)
            tpl.copy(sections = mutable)
        }
    }

    fun saveTemplateDraft(): Boolean {
        val tpl = editingTemplate ?: return false
        val cleanName = tpl.name.trim()
        if (cleanName.isBlank()) {
            showToast("Please enter a template name")
            return false
        }
        val cleanSections = tpl.sections.map {
            it.copy(title = it.title.trim().ifBlank { "Untitled Section" })
        }
        val toSave = tpl.copy(
            name = cleanName,
            description = tpl.description.trim(),
            sections = cleanSections,
            schemaJson = buildTemplateJsonSchema(cleanName, tpl.description.trim(), cleanSections),
            isBuiltIn = false,
            updatedAtMs = currentTimeMillis(),
        )
        upsertAmbientTemplate(toSave)
        isDesigningTemplate = false
        editingTemplate = null
        refreshTemplates(page = 0)
        showToast("Template saved")
        return true
    }

    fun dispose() {
        timerJob?.cancel()
        toastJob?.cancel()
        stopAudioPlaybackIfNeeded()
        discardAudioRecording()
        cancelPipelineJobs()
    }
}

fun formatElapsed(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val mins = safe / 60L
    val secs = safe % 60L
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}
