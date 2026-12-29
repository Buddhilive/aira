package com.buddhilive.aira.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

@Serializable
enum class RecordCategory(val label: String, val tabLabel: String) {
    LAB_REPORT("Lab Report", "Labs"),
    PRESCRIPTION("Prescription", "Rx"),
    PHARMACY_BILL("Pharmacy Bill", "Bills"),
    MEDICAL_IMAGING("Medical Imaging", "Imaging"),
    CLINICAL_NOTE("Clinical Note", "Clinical/Ambient"),
    OTHER("Other", "Other"),
    ;

    companion object {
        fun fromRaw(raw: String?): RecordCategory {
            val normalized = raw?.trim()?.uppercase()?.replace(Regex("[^A-Z0-9]+"), "_") ?: return OTHER
            return when {
                normalized.contains("LAB") || normalized.contains("BLOOD") || normalized.contains("PATHOLOGY") -> LAB_REPORT
                normalized.contains("PRESCRIPTION") || normalized == "RX" -> PRESCRIPTION
                normalized.contains("BILL") || normalized.contains("INVOICE") || normalized.contains("PHARMACY") || normalized.contains("RECEIPT") -> PHARMACY_BILL
                normalized.contains("IMAG") || normalized.contains("RADIOL") || normalized.contains("XRAY") || normalized.contains("X_RAY") || normalized.contains("MRI") || normalized.contains("CT") || normalized.contains("ULTRASOUND") -> MEDICAL_IMAGING
                normalized.contains("CLINICAL") || normalized.contains("DISCHARGE") || normalized.contains("NOTE") || normalized.contains("CONSULT") || normalized.contains("SUMMARY") -> CLINICAL_NOTE
                else -> entries.firstOrNull { it.name == normalized } ?: OTHER
            }
        }
    }
}

@Serializable
enum class RecordStatus(val label: String) {
    PENDING_REVIEW("Pending Review"),
    APPROVED("Approved"),
}

@Serializable
data class Patient(
    val id: String,
    val fullName: String,
    val dobOrAge: String = "",
    val sexGender: String = "",
    val mrn: String = "",
    val bloodGroup: String = "",
    val allergies: String = "",
    val chronicConditions: String = "",
    val contact: String = "",
    val notes: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class RecordSourceFile(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val originalPath: String,
    val sizeBytes: Long = 0L,
    val renderedPagePaths: List<String> = emptyList(),
)

@Serializable
data class LabTestItem(
    val testName: String = "",
    val value: String = "",
    val unit: String = "",
    val referenceRange: String = "",
    val flag: String = "",
)

@Serializable
data class MedicationItem(
    val name: String = "",
    val dosage: String = "",
    val frequency: String = "",
    val duration: String = "",
    val instructions: String = "",
)

@Serializable
data class BillLineItem(
    val itemName: String = "",
    val quantity: String = "",
    val unitPrice: String = "",
    val totalPrice: String = "",
)

@Serializable
data class ImagingDetails(
    val modality: String = "",
    val bodyPart: String = "",
    val findings: String = "",
    val impression: String = "",
)

@Serializable
data class ClinicalNoteDetails(
    val chiefComplaint: String = "",
    val diagnosis: String = "",
    val plan: String = "",
    val provider: String = "",
)

@Serializable
data class StructuredRecordData(
    val labTests: List<LabTestItem> = emptyList(),
    val medications: List<MedicationItem> = emptyList(),
    val prescriber: String = "",
    val billItems: List<BillLineItem> = emptyList(),
    val pharmacyName: String = "",
    val billTotal: String = "",
    val billCurrency: String = "",
    val imaging: ImagingDetails = ImagingDetails(),
    val clinicalNote: ClinicalNoteDetails = ClinicalNoteDetails(),
    val otherFields: List<KeyValueEntry> = emptyList(),
)

@Serializable
data class MedicalRecord(
    val id: String,
    val patientId: String,
    val category: RecordCategory = RecordCategory.OTHER,
    val status: RecordStatus = RecordStatus.PENDING_REVIEW,
    val title: String = "",
    val recordDate: String = "",
    val facilityOrProvider: String = "",
    val summary: String = "",
    val notes: String = "",
    val structuredData: StructuredRecordData = StructuredRecordData(),
    val sourceFiles: List<RecordSourceFile> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
) {
    val allPreviewImagePaths: List<String>
        get() = sourceFiles.flatMap { sf ->
            if (sf.renderedPagePaths.isNotEmpty()) sf.renderedPagePaths else listOf(sf.originalPath)
        }.filter { it.isNotBlank() }
}

data class RecordScanPickResult(
    val acceptedPaths: List<String> = emptyList(),
    val rejectedMessages: List<String> = emptyList(),
)

const val PATIENTS_PAGE_SIZE = 10
val SUPPORTED_RECORD_SCAN_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "pdf")
const val MAX_RECORD_FILE_BYTES = 50L * 1024L * 1024L
const val MAX_PAGES_PER_EXTRACTION_BATCH = 4

const val RECORD_EXTRACTION_SYSTEM_PROMPT =
    "You are AIRA, a clinical medical document extraction assistant powered by MedGemma 2. " +
        "Examine the provided medical scan image(s) carefully and extract all clinically relevant information into a strictly valid JSON object. " +
        "Do NOT fabricate values, reference ranges, dosages, prices, or findings that are not visible in the image(s). " +
        "Leave unreadable or absent fields as empty strings or empty arrays. " +
        "Output ONLY the raw JSON object (no markdown fences, no commentary)."

fun buildRecordExtractionPrompt(
    batchIndex: Int,
    totalBatches: Int,
    defaultDate: String,
): String = buildString {
    if (totalBatches > 1) {
        append("This is page batch ${batchIndex + 1} of $totalBatches from a multi-page medical document.\n")
    }
    append("Extract all medical information from the attached scan image(s) into this exact JSON structure:\n")
    append(
        """
        {
          "category": "LAB_REPORT | PRESCRIPTION | PHARMACY_BILL | MEDICAL_IMAGING | CLINICAL_NOTE | OTHER",
          "title": "Concise descriptive title (3-8 words)",
          "record_date": "YYYY-MM-DD or date printed on document (empty if absent; fallback: $defaultDate)",
          "facility_or_provider": "Hospital, clinic, lab, pharmacy, or doctor name",
          "summary": "2-4 sentence clinical summary of key findings/items",
          "notes": "Additional observations, warnings, or follow-up instructions visible on the document",
          "lab_tests": [
            {"test_name": "", "value": "", "unit": "", "reference_range": "", "flag": "Normal|High|Low|Abnormal|"}
          ],
          "medications": [
            {"name": "", "dosage": "", "frequency": "", "duration": "", "instructions": ""}
          ],
          "prescriber": "",
          "bill_items": [
            {"item_name": "", "quantity": "", "unit_price": "", "total_price": ""}
          ],
          "pharmacy_name": "",
          "bill_total": "",
          "bill_currency": "",
          "imaging": {
            "modality": "",
            "body_part": "",
            "findings": "",
            "impression": ""
          },
          "clinical_note": {
            "chief_complaint": "",
            "diagnosis": "",
            "plan": "",
            "provider": ""
          },
          "other_fields": [
            {"key": "", "value": ""}
          ]
        }
        """.trimIndent(),
    )
    append("\n\nPopulate the section matching the detected category (and any other sections if present on the page). Return ONLY valid JSON:")
}

private val recordLenientJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private fun stripRecordJsonFences(raw: String): String {
    val trimmed = raw.trim()
    val fenced = Regex("```(?:json)?\\s*([\\s\\S]*?)\\s*```", RegexOption.IGNORE_CASE)
        .find(trimmed)
        ?.groupValues
        ?.getOrNull(1)
    if (!fenced.isNullOrBlank()) return fenced.trim()
    val start = trimmed.indexOf('{')
    val end = trimmed.lastIndexOf('}')
    return if (start != -1 && end > start) trimmed.substring(start, end + 1) else trimmed
}

private fun JsonElement?.cleanText(): String = when (this) {
    null -> ""
    is JsonPrimitive -> this.contentOrNull.orEmpty().trim()
    is JsonArray -> this.joinToString("\n") { it.cleanText() }.trim()
    is JsonObject -> this.entries.joinToString("\n") { (k, v) -> "$k: ${v.cleanText()}" }.trim()
}

data class ExtractedRecordDraft(
    val category: RecordCategory,
    val title: String,
    val recordDate: String,
    val facilityOrProvider: String,
    val summary: String,
    val notes: String,
    val structuredData: StructuredRecordData,
)

fun parseExtractedRecordJson(
    rawResponse: String,
    defaultDate: String,
): Result<ExtractedRecordDraft> = runCatching {
    val cleaned = stripRecordJsonFences(rawResponse)
    val root = recordLenientJson.parseToJsonElement(cleaned).jsonObject

    val category = RecordCategory.fromRaw(root["category"].cleanText())
    val title = root["title"].cleanText().ifBlank { "${category.label} — $defaultDate" }
    val recordDate = root["record_date"].cleanText().ifBlank { defaultDate }
    val facility = root["facility_or_provider"].cleanText()
    val summary = root["summary"].cleanText()
    val notes = root["notes"].cleanText()

    val labTests = (root["lab_tests"] as? JsonArray).orEmpty().mapNotNull { el ->
        val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
        val item = LabTestItem(
            testName = o["test_name"].cleanText().ifBlank { o["name"].cleanText() },
            value = o["value"].cleanText().ifBlank { o["result"].cleanText() },
            unit = o["unit"].cleanText(),
            referenceRange = o["reference_range"].cleanText().ifBlank { o["range"].cleanText() },
            flag = o["flag"].cleanText(),
        )
        if (item.testName.isBlank() && item.value.isBlank()) null else item
    }

    val medications = (root["medications"] as? JsonArray).orEmpty().mapNotNull { el ->
        val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
        val item = MedicationItem(
            name = o["name"].cleanText().ifBlank { o["medication"].cleanText() },
            dosage = o["dosage"].cleanText().ifBlank { o["dose"].cleanText() },
            frequency = o["frequency"].cleanText(),
            duration = o["duration"].cleanText(),
            instructions = o["instructions"].cleanText(),
        )
        if (item.name.isBlank()) null else item
    }

    val billItems = (root["bill_items"] as? JsonArray).orEmpty().mapNotNull { el ->
        val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
        val item = BillLineItem(
            itemName = o["item_name"].cleanText().ifBlank { o["name"].cleanText() },
            quantity = o["quantity"].cleanText().ifBlank { o["qty"].cleanText() },
            unitPrice = o["unit_price"].cleanText(),
            totalPrice = o["total_price"].cleanText().ifBlank { o["price"].cleanText() },
        )
        if (item.itemName.isBlank() && item.totalPrice.isBlank()) null else item
    }

    val imgObj = root["imaging"]?.let { runCatching { it.jsonObject }.getOrNull() }
    val imaging = ImagingDetails(
        modality = imgObj?.get("modality").cleanText(),
        bodyPart = imgObj?.get("body_part").cleanText(),
        findings = imgObj?.get("findings").cleanText(),
        impression = imgObj?.get("impression").cleanText(),
    )

    val clinObj = root["clinical_note"]?.let { runCatching { it.jsonObject }.getOrNull() }
    val clinicalNote = ClinicalNoteDetails(
        chiefComplaint = clinObj?.get("chief_complaint").cleanText(),
        diagnosis = clinObj?.get("diagnosis").cleanText(),
        plan = clinObj?.get("plan").cleanText(),
        provider = clinObj?.get("provider").cleanText(),
    )

    val otherFields = (root["other_fields"] as? JsonArray).orEmpty().mapNotNull { el ->
        val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
        val k = o["key"].cleanText()
        val v = o["value"].cleanText()
        if (k.isBlank() && v.isBlank()) null else KeyValueEntry(k, v)
    }

    ExtractedRecordDraft(
        category = category,
        title = title,
        recordDate = recordDate,
        facilityOrProvider = facility,
        summary = summary,
        notes = notes,
        structuredData = StructuredRecordData(
            labTests = labTests,
            medications = medications,
            prescriber = root["prescriber"].cleanText(),
            billItems = billItems,
            pharmacyName = root["pharmacy_name"].cleanText(),
            billTotal = root["bill_total"].cleanText(),
            billCurrency = root["bill_currency"].cleanText(),
            imaging = imaging,
            clinicalNote = clinicalNote,
            otherFields = otherFields,
        ),
    )
}

fun mergeExtractedDrafts(
    drafts: List<ExtractedRecordDraft>,
    defaultDate: String,
): ExtractedRecordDraft {
    if (drafts.isEmpty()) {
        return ExtractedRecordDraft(
            category = RecordCategory.OTHER,
            title = "Medical Record — $defaultDate",
            recordDate = defaultDate,
            facilityOrProvider = "",
            summary = "",
            notes = "",
            structuredData = StructuredRecordData(),
        )
    }
    if (drafts.size == 1) return drafts.first()

    val primaryCategory = drafts.firstOrNull { it.category != RecordCategory.OTHER }?.category ?: RecordCategory.OTHER
    val title = drafts.firstOrNull { it.title.isNotBlank() }?.title ?: "${primaryCategory.label} — $defaultDate"
    val date = drafts.firstOrNull { it.recordDate.isNotBlank() }?.recordDate ?: defaultDate
    val facility = drafts.firstOrNull { it.facilityOrProvider.isNotBlank() }?.facilityOrProvider.orEmpty()
    val summary = drafts.map { it.summary }.filter { it.isNotBlank() }.distinct().joinToString("\n\n")
    val notes = drafts.map { it.notes }.filter { it.isNotBlank() }.distinct().joinToString("\n")

    val mergedImaging = ImagingDetails(
        modality = drafts.firstNotNullOfOrNull { it.structuredData.imaging.modality.takeIf(String::isNotBlank) }.orEmpty(),
        bodyPart = drafts.firstNotNullOfOrNull { it.structuredData.imaging.bodyPart.takeIf(String::isNotBlank) }.orEmpty(),
        findings = drafts.map { it.structuredData.imaging.findings }.filter(String::isNotBlank).joinToString("\n"),
        impression = drafts.map { it.structuredData.imaging.impression }.filter(String::isNotBlank).joinToString("\n"),
    )
    val mergedClinical = ClinicalNoteDetails(
        chiefComplaint = drafts.map { it.structuredData.clinicalNote.chiefComplaint }.filter(String::isNotBlank).distinct().joinToString("; "),
        diagnosis = drafts.map { it.structuredData.clinicalNote.diagnosis }.filter(String::isNotBlank).distinct().joinToString("\n"),
        plan = drafts.map { it.structuredData.clinicalNote.plan }.filter(String::isNotBlank).distinct().joinToString("\n"),
        provider = drafts.firstNotNullOfOrNull { it.structuredData.clinicalNote.provider.takeIf(String::isNotBlank) }.orEmpty(),
    )

    return ExtractedRecordDraft(
        category = primaryCategory,
        title = title,
        recordDate = date,
        facilityOrProvider = facility,
        summary = summary,
        notes = notes,
        structuredData = StructuredRecordData(
            labTests = drafts.flatMap { it.structuredData.labTests },
            medications = drafts.flatMap { it.structuredData.medications },
            prescriber = drafts.firstNotNullOfOrNull { it.structuredData.prescriber.takeIf(String::isNotBlank) }.orEmpty(),
            billItems = drafts.flatMap { it.structuredData.billItems },
            pharmacyName = drafts.firstNotNullOfOrNull { it.structuredData.pharmacyName.takeIf(String::isNotBlank) }.orEmpty(),
            billTotal = drafts.lastOrNull { it.structuredData.billTotal.isNotBlank() }?.structuredData?.billTotal.orEmpty(),
            billCurrency = drafts.firstNotNullOfOrNull { it.structuredData.billCurrency.takeIf(String::isNotBlank) }.orEmpty(),
            imaging = mergedImaging,
            clinicalNote = mergedClinical,
            otherFields = drafts.flatMap { it.structuredData.otherFields },
        ),
    )
}

fun buildPatientChatContextBlock(
    patient: Patient,
    approvedRecords: List<MedicalRecord>,
    linkedAmbientNotes: List<AmbientNote>,
): String = buildString {
    append("\n\n=== ACTIVE PATIENT RECORD CONTEXT ===\n")
    append("Patient ID (internal): ").append(patient.id).append("\n")
    append("Full Name: ").append(patient.fullName).append("\n")
    if (patient.dobOrAge.isNotBlank()) append("DOB / Age: ").append(patient.dobOrAge).append("\n")
    if (patient.sexGender.isNotBlank()) append("Sex / Gender: ").append(patient.sexGender).append("\n")
    if (patient.mrn.isNotBlank()) append("MRN / Patient ID: ").append(patient.mrn).append("\n")
    if (patient.bloodGroup.isNotBlank()) append("Blood Group: ").append(patient.bloodGroup).append("\n")
    if (patient.allergies.isNotBlank()) append("Allergies: ").append(patient.allergies).append("\n")
    if (patient.chronicConditions.isNotBlank()) append("Chronic Conditions: ").append(patient.chronicConditions).append("\n")
    if (patient.notes.isNotBlank()) append("Profile Notes: ").append(patient.notes).append("\n")

    append("\nApproved Medical Records (${approvedRecords.size}):\n")
    if (approvedRecords.isEmpty()) {
        append("- None on file yet.\n")
    } else {
        approvedRecords.forEach { rec ->
            val datePart = rec.recordDate.ifBlank { "Date unknown" }
            val summarySnippet = rec.summary.replace("\n", " ").take(220)
            append("- [record_id=${rec.id}] (${rec.category.label} | $datePart) ${rec.title}")
            if (summarySnippet.isNotBlank()) {
                append(" — $summarySnippet")
            }
            append("\n")
        }
    }

    if (linkedAmbientNotes.isNotEmpty()) {
        append("\nLinked Ambient Clinical Notes (${linkedAmbientNotes.size}):\n")
        linkedAmbientNotes.forEach { note ->
            val datePart = note.patientInfo.encounterDate.ifBlank { "Date unknown" }
            val snippet = note.sections.firstOrNull()?.let { sec ->
                sec.textValue.ifBlank { sec.listItems.joinToString("; ") }
            }.orEmpty().replace("\n", " ").take(180)
            append("- [ambient_note_id=${note.id}] (${note.templateName} | $datePart) ${note.title}")
            if (snippet.isNotBlank()) {
                append(" — $snippet")
            }
            append("\n")
        }
    }

    append(
        "\nInstructions: Answer questions about this patient accurately using their record above. " +
            "When you need complete structured details (e.g., exact lab values, reference ranges, medication dosages, imaging findings, or full ambient notes), " +
            "call the `get_patient_record_details` or `get_ambient_note_details` tool with the corresponding ID. " +
            "Do not fabricate findings not present in the patient's records.\n" +
            "=== END PATIENT RECORD CONTEXT ===",
    )
}

fun formatMedicalRecordDetailedText(record: MedicalRecord): String = buildString {
    append("Record ID: ${record.id}\n")
    append("Category: ${record.category.label}\n")
    append("Title: ${record.title}\n")
    if (record.recordDate.isNotBlank()) append("Date: ${record.recordDate}\n")
    if (record.facilityOrProvider.isNotBlank()) append("Facility/Provider: ${record.facilityOrProvider}\n")
    if (record.summary.isNotBlank()) append("Summary: ${record.summary}\n")
    if (record.notes.isNotBlank()) append("Notes: ${record.notes}\n")

    val sd = record.structuredData
    if (sd.labTests.isNotEmpty()) {
        append("\nLab Tests:\n")
        sd.labTests.forEach { t ->
            append("- ${t.testName}: ${t.value} ${t.unit}".trim())
            if (t.referenceRange.isNotBlank()) append(" (Ref: ${t.referenceRange})")
            if (t.flag.isNotBlank()) append(" [${t.flag}]")
            append("\n")
        }
    }
    if (sd.medications.isNotEmpty()) {
        append("\nMedications:\n")
        if (sd.prescriber.isNotBlank()) append("Prescriber: ${sd.prescriber}\n")
        sd.medications.forEach { m ->
            append("- ${m.name}")
            if (m.dosage.isNotBlank()) append(" | ${m.dosage}")
            if (m.frequency.isNotBlank()) append(" | ${m.frequency}")
            if (m.duration.isNotBlank()) append(" | ${m.duration}")
            if (m.instructions.isNotBlank()) append(" (${m.instructions})")
            append("\n")
        }
    }
    if (sd.billItems.isNotEmpty() || sd.billTotal.isNotBlank()) {
        append("\nPharmacy Bill:\n")
        if (sd.pharmacyName.isNotBlank()) append("Pharmacy: ${sd.pharmacyName}\n")
        sd.billItems.forEach { b ->
            append("- ${b.itemName} x${b.quantity.ifBlank { "1" }}: ${b.totalPrice.ifBlank { b.unitPrice }}\n")
        }
        if (sd.billTotal.isNotBlank()) {
            append("Total: ${sd.billCurrency} ${sd.billTotal}\n".trim() + "\n")
        }
    }
    if (sd.imaging.modality.isNotBlank() || sd.imaging.findings.isNotBlank() || sd.imaging.impression.isNotBlank()) {
        append("\nMedical Imaging:\n")
        if (sd.imaging.modality.isNotBlank()) append("Modality: ${sd.imaging.modality}\n")
        if (sd.imaging.bodyPart.isNotBlank()) append("Body Part: ${sd.imaging.bodyPart}\n")
        if (sd.imaging.findings.isNotBlank()) append("Findings: ${sd.imaging.findings}\n")
        if (sd.imaging.impression.isNotBlank()) append("Impression: ${sd.imaging.impression}\n")
    }
    if (sd.clinicalNote.chiefComplaint.isNotBlank() || sd.clinicalNote.diagnosis.isNotBlank() || sd.clinicalNote.plan.isNotBlank()) {
        append("\nClinical Note:\n")
        if (sd.clinicalNote.provider.isNotBlank()) append("Provider: ${sd.clinicalNote.provider}\n")
        if (sd.clinicalNote.chiefComplaint.isNotBlank()) append("Chief Complaint: ${sd.clinicalNote.chiefComplaint}\n")
        if (sd.clinicalNote.diagnosis.isNotBlank()) append("Diagnosis: ${sd.clinicalNote.diagnosis}\n")
        if (sd.clinicalNote.plan.isNotBlank()) append("Plan: ${sd.clinicalNote.plan}\n")
    }
    if (sd.otherFields.isNotEmpty()) {
        append("\nAdditional Fields:\n")
        sd.otherFields.forEach { kv ->
            append("- ${kv.key}: ${kv.value}\n")
        }
    }
}.trimEnd()
