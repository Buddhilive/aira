package com.buddhilive.aira.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PatientModelsTest {
    @Test
    fun parseLabReportJsonExtractsStructuredTests() {
        val raw = """
            ```json
            {
              "category": "LAB_REPORT",
              "title": "Complete Blood Count",
              "record_date": "2026-12-10",
              "facility_or_provider": "City Diagnostics Lab",
              "summary": "Mildly elevated WBC; hemoglobin within normal range.",
              "notes": "Fasting sample.",
              "lab_tests": [
                {"test_name": "Hemoglobin", "value": "13.8", "unit": "g/dL", "reference_range": "12.0-16.0", "flag": "Normal"},
                {"test_name": "WBC", "value": "11.4", "unit": "10^3/uL", "reference_range": "4.0-10.5", "flag": "High"}
              ]
            }
            ```
        """.trimIndent()

        val parsed = parseExtractedRecordJson(raw, "2026-12-29").getOrThrow()
        assertEquals(RecordCategory.LAB_REPORT, parsed.category)
        assertEquals("Complete Blood Count", parsed.title)
        assertEquals("2026-12-10", parsed.recordDate)
        assertEquals("City Diagnostics Lab", parsed.facilityOrProvider)
        assertEquals(2, parsed.structuredData.labTests.size)
        assertEquals("WBC", parsed.structuredData.labTests[1].testName)
        assertEquals("High", parsed.structuredData.labTests[1].flag)
    }

    @Test
    fun mergeMultiBatchDraftsCombinesListsAndSummaries() {
        val batch1 = ExtractedRecordDraft(
            category = RecordCategory.PRESCRIPTION,
            title = "Cardiology Prescription",
            recordDate = "2026-12-15",
            facilityOrProvider = "Heart Clinic",
            summary = "Started antihypertensive therapy.",
            notes = "Take in morning.",
            structuredData = StructuredRecordData(
                prescriber = "Dr. Patel",
                medications = listOf(MedicationItem(name = "Amlodipine", dosage = "5mg")),
            ),
        )
        val batch2 = ExtractedRecordDraft(
            category = RecordCategory.OTHER,
            title = "Page 2",
            recordDate = "",
            facilityOrProvider = "",
            summary = "Added statin for lipid control.",
            notes = "",
            structuredData = StructuredRecordData(
                medications = listOf(MedicationItem(name = "Atorvastatin", dosage = "20mg")),
            ),
        )

        val merged = mergeExtractedDrafts(listOf(batch1, batch2), "2026-12-29")
        assertEquals(RecordCategory.PRESCRIPTION, merged.category)
        assertEquals("Cardiology Prescription", merged.title)
        assertEquals("Dr. Patel", merged.structuredData.prescriber)
        assertEquals(2, merged.structuredData.medications.size)
        assertTrue(merged.summary.contains("antihypertensive"))
        assertTrue(merged.summary.contains("statin"))
    }

    @Test
    fun buildPatientChatContextIncludesApprovedRecordsAndToolHints() {
        val patient = Patient(
            id = "pat-1",
            fullName = "Jane Doe",
            dobOrAge = "1988-03-14",
            allergies = "Penicillin",
            chronicConditions = "Asthma",
        )
        val record = MedicalRecord(
            id = "rec-1",
            patientId = "pat-1",
            category = RecordCategory.LAB_REPORT,
            status = RecordStatus.APPROVED,
            title = "Lipid Panel",
            recordDate = "2026-11-20",
            summary = "LDL 142 mg/dL (borderline high).",
        )
        val block = buildPatientChatContextBlock(patient, listOf(record), emptyList())
        assertTrue(block.contains("Jane Doe"))
        assertTrue(block.contains("Penicillin"))
        assertTrue(block.contains("record_id=rec-1"))
        assertTrue(block.contains("get_patient_record_details"))
    }
}
