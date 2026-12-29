package com.buddhilive.aira.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.buddhilive.aira.cancelActiveRecordExtraction
import com.buddhilive.aira.currentDateIso
import com.buddhilive.aira.currentTimeMillis
import com.buddhilive.aira.deleteMedicalRecordAndCleanup
import com.buddhilive.aira.deletePatientAndCleanup
import com.buddhilive.aira.extractRecordBatchWithMedGemma
import com.buddhilive.aira.getPatient
import com.buddhilive.aira.importRecordScanFiles
import com.buddhilive.aira.linkAmbientNoteToPatient
import com.buddhilive.aira.listAmbientNotesForPatient
import com.buddhilive.aira.listMedicalRecords
import com.buddhilive.aira.listPatients
import com.buddhilive.aira.model.AmbientNote
import com.buddhilive.aira.model.ExtractedRecordDraft
import com.buddhilive.aira.model.MAX_PAGES_PER_EXTRACTION_BATCH
import com.buddhilive.aira.model.MedicalRecord
import com.buddhilive.aira.model.PATIENTS_PAGE_SIZE
import com.buddhilive.aira.model.PagedResult
import com.buddhilive.aira.model.Patient
import com.buddhilive.aira.model.RECORD_EXTRACTION_SYSTEM_PROMPT
import com.buddhilive.aira.model.RecordCategory
import com.buddhilive.aira.model.RecordStatus
import com.buddhilive.aira.model.buildRecordExtractionPrompt
import com.buddhilive.aira.model.mergeExtractedDrafts
import com.buddhilive.aira.model.parseExtractedRecordJson
import com.buddhilive.aira.pickRecordScanFiles
import com.buddhilive.aira.upsertMedicalRecord
import com.buddhilive.aira.upsertPatient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class PatientScreenPhase {
    LIST,
    PATIENT_FORM,
    PROFILE,
    ADD_RECORD,
    REVIEW_RECORD,
}

class PatientStateHolder(
    private val scope: CoroutineScope,
    private val isModelReadyProvider: () -> Boolean,
    private val isEngineBusyProvider: () -> Boolean,
    private val ensureEngineReadyAction: () -> Unit,
    private val onPatientDeleted: (String) -> Unit = {},
) {
    var phase by mutableStateOf(PatientScreenPhase.LIST)
        private set

    // Paginated directory
    var patientsPage by mutableStateOf(PagedResult<Patient>(pageSize = PATIENTS_PAGE_SIZE))
        private set
    var searchQuery by mutableStateOf("")
        private set

    // Active patient & form
    var selectedPatient by mutableStateOf<Patient?>(null)
        private set
    var editingPatient by mutableStateOf<Patient?>(null)
        private set

    // Profile records & filters
    var patientRecords by mutableStateOf<List<MedicalRecord>>(emptyList())
        private set
    var linkedAmbientNotes by mutableStateOf<List<AmbientNote>>(emptyList())
        private set
    var selectedCategoryTab by mutableStateOf<RecordCategory?>(null) // null = All
        private set

    // Add / Extract / Review Record state
    var pendingUploadPaths by mutableStateOf<List<String>>(emptyList())
        private set
    var uploadErrors by mutableStateOf<List<String>>(emptyList())
        private set
    var activeRecord by mutableStateOf<MedicalRecord?>(null)
        private set
    var isExtracting by mutableStateOf(false)
        private set
    var extractionProgressText by mutableStateOf<String?>(null)
        private set
    var extractionError by mutableStateOf<String?>(null)
        private set
    var toastMessage by mutableStateOf<String?>(null)
        private set

    private var extractionJob: Job? = null
    private var toastJob: Job? = null
    private var idCounter = 1L

    val isUsingEngine: Boolean
        get() = isExtracting

    init {
        refreshPatients()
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

    // ---- Directory Pagination & Search ----

    fun refreshPatients(page: Int = patientsPage.page) {
        patientsPage = listPatients(searchQuery, page, PATIENTS_PAGE_SIZE)
    }

    fun updateSearch(query: String) {
        searchQuery = query
        refreshPatients(page = 0)
    }

    fun setPageIndex(page: Int) {
        refreshPatients(page = page.coerceIn(0, (patientsPage.totalPages - 1).coerceAtLeast(0)))
    }

    fun backToList() {
        cancelExtraction()
        selectedPatient = null
        editingPatient = null
        activeRecord = null
        pendingUploadPaths = emptyList()
        uploadErrors = emptyList()
        extractionError = null
        phase = PatientScreenPhase.LIST
        refreshPatients()
    }

    // ---- Patient CRUD ----

    fun openNewPatientForm() {
        editingPatient = null
        phase = PatientScreenPhase.PATIENT_FORM
    }

    fun openEditPatientForm(patient: Patient) {
        editingPatient = patient
        phase = PatientScreenPhase.PATIENT_FORM
    }

    fun cancelPatientForm() {
        editingPatient = null
        phase = if (selectedPatient != null) PatientScreenPhase.PROFILE else PatientScreenPhase.LIST
    }

    fun savePatient(
        fullName: String,
        dobOrAge: String,
        sexGender: String,
        mrn: String,
        bloodGroup: String,
        allergies: String,
        chronicConditions: String,
        contact: String,
        notes: String,
    ) {
        val cleanedName = fullName.trim()
        if (cleanedName.isEmpty()) return
        val now = currentTimeMillis()
        val existing = editingPatient
        val saved = Patient(
            id = existing?.id ?: nextId("pat"),
            fullName = cleanedName,
            dobOrAge = dobOrAge.trim(),
            sexGender = sexGender.trim(),
            mrn = mrn.trim(),
            bloodGroup = bloodGroup.trim(),
            allergies = allergies.trim(),
            chronicConditions = chronicConditions.trim(),
            contact = contact.trim(),
            notes = notes.trim(),
            createdAtMs = existing?.createdAtMs ?: now,
            updatedAtMs = now,
        )
        upsertPatient(saved)
        editingPatient = null
        refreshPatients()
        openPatientProfile(saved.id)
        showToast(if (existing == null) "Patient added" else "Patient updated")
    }

    fun deletePatient(patientId: String) {
        cancelExtraction()
        deletePatientAndCleanup(patientId)
        onPatientDeleted(patientId)
        if (selectedPatient?.id == patientId) {
            selectedPatient = null
            activeRecord = null
            phase = PatientScreenPhase.LIST
        }
        refreshPatients()
        showToast("Patient deleted (linked chats and notes unlinked)")
    }

    // ---- Patient Profile ----

    fun openPatientProfile(patientId: String) {
        val patient = getPatient(patientId) ?: return
        selectedPatient = patient
        activeRecord = null
        selectedCategoryTab = null
        refreshActivePatientRecords()
        phase = PatientScreenPhase.PROFILE
    }

    fun refreshActivePatientRecords() {
        val pid = selectedPatient?.id ?: return
        selectedPatient = getPatient(pid)
        patientRecords = listMedicalRecords(pid, categoryFilter = null, includePending = true)
        linkedAmbientNotes = listAmbientNotesForPatient(pid)
    }

    fun selectCategoryTab(category: RecordCategory?) {
        selectedCategoryTab = category
    }

    fun unlinkAmbientNote(noteId: String) {
        linkAmbientNoteToPatient(noteId, null)
        refreshActivePatientRecords()
        showToast("Ambient note unlinked from patient")
    }

    // ---- Add / Extract / Review Medical Record ----

    fun openAddRecordScreen() {
        if (selectedPatient == null) return
        pendingUploadPaths = emptyList()
        uploadErrors = emptyList()
        extractionError = null
        activeRecord = null
        phase = PatientScreenPhase.ADD_RECORD
    }

    fun backToProfile() {
        cancelExtraction()
        activeRecord = null
        pendingUploadPaths = emptyList()
        uploadErrors = emptyList()
        extractionError = null
        refreshActivePatientRecords()
        phase = PatientScreenPhase.PROFILE
    }

    fun pickScanFiles() {
        val result = pickRecordScanFiles()
        if (result.acceptedPaths.isNotEmpty()) {
            pendingUploadPaths = (pendingUploadPaths + result.acceptedPaths).distinct()
        }
        uploadErrors = result.rejectedMessages
    }

    fun removePendingUploadPath(path: String) {
        pendingUploadPaths = pendingUploadPaths.filterNot { it == path }
    }

    fun dismissUploadErrors() {
        uploadErrors = emptyList()
    }

    fun startManualRecord() {
        val patient = selectedPatient ?: return
        val now = currentTimeMillis()
        val recordId = nextId("rec")
        val draft = MedicalRecord(
            id = recordId,
            patientId = patient.id,
            category = RecordCategory.OTHER,
            status = RecordStatus.PENDING_REVIEW,
            title = "",
            recordDate = currentDateIso(),
            createdAtMs = now,
            updatedAtMs = now,
        )
        upsertMedicalRecord(draft)
        activeRecord = draft
        extractionError = null
        phase = PatientScreenPhase.REVIEW_RECORD
    }

    fun importAndExtractPendingScans() {
        val patient = selectedPatient ?: return
        val paths = pendingUploadPaths
        if (paths.isEmpty()) return

        if (isEngineBusyProvider()) {
            extractionError = "MedGemma 2 is busy with another task. Please wait a moment and try again."
            return
        }

        val now = currentTimeMillis()
        val recordId = nextId("rec")
        extractionError = null
        isExtracting = true
        extractionProgressText = "Importing and preparing scan pages…"

        extractionJob?.cancel()
        extractionJob = scope.launch {
            try {
                val importedFiles = importRecordScanFiles(patient.id, recordId, paths)
                val allPages = importedFiles.flatMap { sf ->
                    if (sf.renderedPagePaths.isNotEmpty()) sf.renderedPagePaths else listOf(sf.originalPath)
                }.filter { it.isNotBlank() }

                val initialRecord = MedicalRecord(
                    id = recordId,
                    patientId = patient.id,
                    category = RecordCategory.OTHER,
                    status = RecordStatus.PENDING_REVIEW,
                    title = importedFiles.firstOrNull()?.fileName?.substringBeforeLast('.') ?: "Scanned Record",
                    recordDate = currentDateIso(),
                    sourceFiles = importedFiles,
                    createdAtMs = now,
                    updatedAtMs = now,
                )
                upsertMedicalRecord(initialRecord)
                activeRecord = initialRecord
                pendingUploadPaths = emptyList()

                if (!isModelReadyProvider()) {
                    isExtracting = false
                    extractionProgressText = null
                    extractionError = "MedGemma 2 is not downloaded yet. Saved scan as Pending Review — you can fill fields manually or extract after downloading."
                    phase = PatientScreenPhase.REVIEW_RECORD
                    return@launch
                }

                ensureEngineReadyAction()
                val extracted = runMedGemmaExtraction(initialRecord, allPages)
                upsertMedicalRecord(extracted)
                activeRecord = extracted
                isExtracting = false
                extractionProgressText = null
                phase = PatientScreenPhase.REVIEW_RECORD
                showToast("Extraction complete — please verify and approve")
            } catch (e: CancellationException) {
                isExtracting = false
                extractionProgressText = null
            } catch (e: Throwable) {
                isExtracting = false
                extractionProgressText = null
                extractionError = e.message ?: "Extraction failed. You can edit the draft manually or retry."
                if (activeRecord != null) {
                    phase = PatientScreenPhase.REVIEW_RECORD
                }
            }
        }
    }

    fun reextractActiveRecord() {
        val record = activeRecord ?: return
        val pages = record.allPreviewImagePaths
        if (pages.isEmpty()) {
            extractionError = "This record has no attached scan images to extract from."
            return
        }
        if (!isModelReadyProvider()) {
            extractionError = "MedGemma 2 model is not ready. Download it in Settings first."
            return
        }
        if (isEngineBusyProvider()) {
            extractionError = "MedGemma 2 is currently busy with another task."
            return
        }

        extractionError = null
        isExtracting = true
        extractionProgressText = "Preparing re-extraction…"

        extractionJob?.cancel()
        extractionJob = scope.launch {
            try {
                ensureEngineReadyAction()
                val extracted = runMedGemmaExtraction(record, pages)
                upsertMedicalRecord(extracted)
                activeRecord = extracted
                isExtracting = false
                extractionProgressText = null
                showToast("Re-extraction complete — review changes and save/approve")
            } catch (e: CancellationException) {
                isExtracting = false
                extractionProgressText = null
            } catch (e: Throwable) {
                isExtracting = false
                extractionProgressText = null
                extractionError = e.message ?: "Re-extraction failed."
            }
        }
    }

    private suspend fun runMedGemmaExtraction(
        baseRecord: MedicalRecord,
        allPages: List<String>,
    ): MedicalRecord {
        if (allPages.isEmpty()) return baseRecord
        val batches = allPages.chunked(MAX_PAGES_PER_EXTRACTION_BATCH)
        val defaultDate = currentDateIso()
        val drafts = mutableListOf<ExtractedRecordDraft>()

        batches.forEachIndexed { idx, batch ->
            extractionProgressText = if (batches.size == 1) {
                "Extracting medical information with MedGemma 2…"
            } else {
                "Extracting batch ${idx + 1} of ${batches.size} (${batch.size} page(s)) with MedGemma 2…"
            }
            val prompt = buildRecordExtractionPrompt(
                batchIndex = idx,
                totalBatches = batches.size,
                defaultDate = defaultDate,
            )
            val raw = extractRecordBatchWithMedGemma(
                imagePaths = batch,
                systemPrompt = RECORD_EXTRACTION_SYSTEM_PROMPT,
                prompt = prompt,
            )
            val parsed = parseExtractedRecordJson(raw, defaultDate).getOrElse {
                ExtractedRecordDraft(
                    category = RecordCategory.OTHER,
                    title = baseRecord.title.ifBlank { "Medical Record — $defaultDate" },
                    recordDate = defaultDate,
                    facilityOrProvider = "",
                    summary = raw.trim().take(1200),
                    notes = "",
                    structuredData = baseRecord.structuredData,
                )
            }
            drafts += parsed
        }

        val merged = mergeExtractedDrafts(drafts, defaultDate)
        return baseRecord.copy(
            category = merged.category,
            title = merged.title,
            recordDate = merged.recordDate,
            facilityOrProvider = merged.facilityOrProvider,
            summary = merged.summary,
            notes = merged.notes,
            structuredData = merged.structuredData,
            updatedAtMs = currentTimeMillis(),
        )
    }

    fun cancelExtraction() {
        extractionJob?.cancel()
        extractionJob = null
        if (isExtracting) {
            cancelActiveRecordExtraction()
        }
        isExtracting = false
        extractionProgressText = null
    }

    fun openRecordReview(record: MedicalRecord) {
        activeRecord = record
        extractionError = null
        phase = PatientScreenPhase.REVIEW_RECORD
    }

    fun updateActiveRecord(transform: (MedicalRecord) -> MedicalRecord) {
        val current = activeRecord ?: return
        activeRecord = transform(current)
    }

    fun saveActiveRecordAsDraft() {
        val current = activeRecord ?: return
        val updated = current.copy(
            status = RecordStatus.PENDING_REVIEW,
            title = current.title.trim().ifBlank { "${current.category.label} — ${current.recordDate.ifBlank { currentDateIso() }}" },
            updatedAtMs = currentTimeMillis(),
        )
        upsertMedicalRecord(updated)
        activeRecord = updated
        refreshActivePatientRecords()
        showToast("Saved as Pending Review draft")
    }

    fun approveActiveRecord() {
        val current = activeRecord ?: return
        val updated = current.copy(
            status = RecordStatus.APPROVED,
            title = current.title.trim().ifBlank { "${current.category.label} — ${current.recordDate.ifBlank { currentDateIso() }}" },
            updatedAtMs = currentTimeMillis(),
        )
        upsertMedicalRecord(updated)
        activeRecord = updated
        refreshActivePatientRecords()
        phase = PatientScreenPhase.PROFILE
        showToast("Record approved and added to patient profile")
    }

    fun saveEditedApprovedRecord() {
        val current = activeRecord ?: return
        val updated = current.copy(
            title = current.title.trim().ifBlank { "${current.category.label} — ${current.recordDate.ifBlank { currentDateIso() }}" },
            updatedAtMs = currentTimeMillis(),
        )
        upsertMedicalRecord(updated)
        activeRecord = updated
        refreshActivePatientRecords()
        phase = PatientScreenPhase.PROFILE
        showToast("Record changes saved")
    }

    fun deleteRecord(recordId: String) {
        val pid = selectedPatient?.id ?: activeRecord?.patientId ?: return
        deleteMedicalRecordAndCleanup(pid, recordId)
        if (activeRecord?.id == recordId) {
            activeRecord = null
            phase = PatientScreenPhase.PROFILE
        }
        refreshActivePatientRecords()
        showToast("Record deleted")
    }

    fun dispose() {
        cancelExtraction()
        toastJob?.cancel()
    }
}
