package com.buddhilive.aira.inference

import com.buddhilive.aira.data.AiraDatabase
import com.buddhilive.aira.model.RecordCategory
import com.buddhilive.aira.model.RecordStatus
import com.buddhilive.aira.model.formatAmbientNoteAsMarkdown
import com.buddhilive.aira.model.formatMedicalRecordDetailedText
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool

class PatientRecordToolSet : ToolSet {
    @Tool(
        description = "Fetch the complete structured details of a specific approved patient medical record " +
            "(including exact lab values, reference ranges, medications, dosages, bill items, imaging findings, or clinical notes).",
    )
    fun get_patient_record_details(
        @ToolParam(description = "The record_id from the active patient's medical record summary list.")
        recordId: String,
    ): String {
        val record = AiraDatabase.getMedicalRecord(recordId.trim())
            ?: return "Record not found for id: $recordId"
        if (record.status != RecordStatus.APPROVED) {
            return "Record $recordId is still pending review and cannot be used in clinical Q&A yet."
        }
        return formatMedicalRecordDetailedText(record)
    }

    @Tool(
        description = "Fetch the complete structured content of a linked Ambient Clinical Note for the patient.",
    )
    fun get_ambient_note_details(
        @ToolParam(description = "The ambient_note_id from the active patient's linked ambient notes list.")
        ambientNoteId: String,
    ): String {
        val note = AiraDatabase.getAmbientNote(ambientNoteId.trim())
            ?: return "Ambient note not found for id: $ambientNoteId"
        return formatAmbientNoteAsMarkdown(note)
    }

    @Tool(
        description = "List approved medical records for a patient filtered by category " +
            "(LAB_REPORT, PRESCRIPTION, PHARMACY_BILL, MEDICAL_IMAGING, CLINICAL_NOTE, OTHER).",
    )
    fun list_patient_records_by_category(
        @ToolParam(description = "The internal patient ID from the active patient context.")
        patientId: String,
        @ToolParam(description = "Record category filter (e.g. LAB_REPORT, PRESCRIPTION, MEDICAL_IMAGING).")
        category: String,
    ): String {
        val parsed = RecordCategory.fromRaw(category)
        val records = AiraDatabase.listMedicalRecords(
            patientId = patientId.trim(),
            categoryFilter = parsed,
            includePending = false,
        )
        if (records.isEmpty()) {
            return "No approved ${parsed.label} records found for patient $patientId."
        }
        return records.joinToString("\n\n") { formatMedicalRecordDetailedText(it) }
    }
}

object PatientToolRegistration {
    @Volatile
    private var registered = false

    fun ensureRegistered() {
        if (registered) return
        synchronized(this) {
            if (registered) return
            ToolRegistry.register(tool(PatientRecordToolSet()))
            registered = true
        }
    }
}
