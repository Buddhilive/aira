package com.buddhilive.aira.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

enum class AppDestination {
    CHAT,
    AMBIENT,
    PATIENTS,
    TEMPLATES,
}

@Serializable
enum class TemplateFieldType(val label: String, val schemaHint: String) {
    PARAGRAPH("Paragraph", "Free-form clinical prose string"),
    BULLET_LIST("Bullet List", "Array of concise string bullet points"),
    KEY_VALUE("Key-Value Pairs", "Array of {key, value} objects"),
    CHECKLIST("Checklist", "Array of {label, checked} objects"),
}

@Serializable
data class TemplateSection(
    val id: String,
    val title: String,
    val instructions: String = "",
    val fieldType: TemplateFieldType = TemplateFieldType.PARAGRAPH,
    val required: Boolean = true,
) {
    val jsonKey: String
        get() = slugifySectionKey(title).ifBlank { id.replace(Regex("[^a-zA-Z0-9_]"), "_").lowercase() }
}

@Serializable
data class NoteTemplate(
    val id: String,
    val name: String,
    val description: String = "",
    val sections: List<TemplateSection> = emptyList(),
    val schemaJson: String = "",
    val isBuiltIn: Boolean = false,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class PatientInfo(
    val name: String = "",
    val ageOrDob: String = "",
    val sexGender: String = "",
    val patientId: String = "",
    val encounterDate: String = "",
)

@Serializable
data class KeyValueEntry(
    val key: String = "",
    val value: String = "",
)

@Serializable
data class ChecklistEntry(
    val label: String = "",
    val checked: Boolean = false,
)

@Serializable
data class NoteSectionValue(
    val sectionId: String,
    val title: String,
    val fieldType: TemplateFieldType = TemplateFieldType.PARAGRAPH,
    val textValue: String = "",
    val listItems: List<String> = emptyList(),
    val kvPairs: List<KeyValueEntry> = emptyList(),
    val checklistItems: List<ChecklistEntry> = emptyList(),
)

@Serializable
data class AmbientNote(
    val id: String,
    val title: String,
    val templateId: String,
    val templateName: String,
    val patientId: String? = null,
    val patientInfo: PatientInfo = PatientInfo(),
    val sections: List<NoteSectionValue> = emptyList(),
    val rawTranscript: String = "",
    val audioFilePath: String? = null,
    val audioDurationSeconds: Double = 0.0,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

data class PagedResult<T>(
    val items: List<T> = emptyList(),
    val totalCount: Int = 0,
    val page: Int = 0,
    val pageSize: Int = 10,
) {
    val totalPages: Int
        get() = if (totalCount <= 0 || pageSize <= 0) 1 else ((totalCount + pageSize - 1) / pageSize)
}

data class AudioInputDevice(
    val id: String,
    val name: String,
)

enum class AmbientSessionPhase {
    IDLE,
    RECORDING,
    TEMPLATE_SELECT,
    GENERATING,
    REVIEW,
    VIEW_SAVED,
}

enum class AmbientBgStage {
    IDLE,
    TRANSCRIBING,
    WAITING_FOR_TEMPLATE,
    GENERATING,
    READY,
    ERROR,
}

data class AmbientParsedOutput(
    val title: String,
    val patientInfo: PatientInfo,
    val sections: List<NoteSectionValue>,
)

const val BUILT_IN_SOAP_TEMPLATE_ID = "builtin-soap-note"
const val AMBIENT_PAGE_SIZE = 10
const val AMBIENT_MAX_CHUNK_SECONDS = 28.0
const val AMBIENT_WARN_SECONDS_DEFAULT = 20 * 60

const val AMBIENT_TRANSCRIBE_PROMPT =
    "Transcribe this clinical audio segment accurately and verbatim. " +
        "Preserve medical terminology, medications, dosages, vital signs, and speaker intent. " +
        "Output ONLY the transcript text with no preamble, summary, or markdown."

const val AMBIENT_NOTE_SYSTEM_PROMPT =
    "You are AIRA, an AI clinical ambient scribe powered by MedGemma 2. " +
        "Convert the clinical encounter transcript into a strictly valid JSON object matching the provided JSON Schema. " +
        "Extract patient demographics into patient_info ONLY when explicitly stated in the transcript; leave unmentioned fields as empty strings. " +
        "Do NOT fabricate vital signs, exam findings, diagnoses, or medications that were not discussed. " +
        "Output ONLY the raw JSON object (no markdown fences, no commentary)."

private val prettySchemaJson = Json { prettyPrint = true }
private val lenientParserJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

fun slugifySectionKey(title: String): String {
    val cleaned = title.trim()
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "_")
        .trim('_')
    return if (cleaned.isNotEmpty() && cleaned.first().isDigit()) "s_$cleaned" else cleaned
}

fun buildTemplateJsonSchema(
    name: String,
    description: String,
    sections: List<TemplateSection>,
): String {
    val schema = buildJsonObject {
        put("\$schema", "https://json-schema.org/draft/2020-12/schema")
        put("title", name.trim().ifBlank { "Clinical Note" })
        if (description.isNotBlank()) {
            put("description", description.trim())
        }
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("note_title") {
                put("type", "string")
                put("description", "Concise clinical encounter title (3-8 words).")
            }
            putJsonObject("patient_info") {
                put("type", "object")
                put("description", "Patient demographics extracted only if mentioned in transcript.")
                putJsonObject("properties") {
                    putJsonObject("name") { put("type", "string") }
                    putJsonObject("age_or_dob") { put("type", "string") }
                    putJsonObject("sex_gender") { put("type", "string") }
                    putJsonObject("patient_id") { put("type", "string") }
                    putJsonObject("encounter_date") { put("type", "string") }
                }
            }
            val usedKeys = mutableSetOf("note_title", "patient_info")
            sections.forEachIndexed { idx, section ->
                var key = section.jsonKey.ifBlank { "section_${idx + 1}" }
                var suffix = 2
                while (!usedKeys.add(key)) {
                    key = "${section.jsonKey.ifBlank { "section_${idx + 1}" }}_$suffix"
                    suffix++
                }
                putJsonObject(key) {
                    val desc = buildString {
                        append(section.title.trim().ifBlank { "Section ${idx + 1}" })
                        if (section.instructions.isNotBlank()) {
                            append(": ")
                            append(section.instructions.trim())
                        }
                    }
                    put("description", desc)
                    when (section.fieldType) {
                        TemplateFieldType.PARAGRAPH -> {
                            put("type", "string")
                        }
                        TemplateFieldType.BULLET_LIST -> {
                            put("type", "array")
                            putJsonObject("items") { put("type", "string") }
                        }
                        TemplateFieldType.KEY_VALUE -> {
                            put("type", "array")
                            putJsonObject("items") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("key") { put("type", "string") }
                                    putJsonObject("value") { put("type", "string") }
                                }
                                putJsonArray("required") {
                                    add(JsonPrimitive("key"))
                                    add(JsonPrimitive("value"))
                                }
                            }
                        }
                        TemplateFieldType.CHECKLIST -> {
                            put("type", "array")
                            putJsonObject("items") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("label") { put("type", "string") }
                                    putJsonObject("checked") { put("type", "boolean") }
                                }
                                putJsonArray("required") {
                                    add(JsonPrimitive("label"))
                                    add(JsonPrimitive("checked"))
                                }
                            }
                        }
                    }
                }
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("note_title"))
            add(JsonPrimitive("patient_info"))
            val usedKeys = mutableSetOf("note_title", "patient_info")
            sections.forEachIndexed { idx, section ->
                var key = section.jsonKey.ifBlank { "section_${idx + 1}" }
                var suffix = 2
                while (!usedKeys.add(key)) {
                    key = "${section.jsonKey.ifBlank { "section_${idx + 1}" }}_$suffix"
                    suffix++
                }
                if (section.required) {
                    add(JsonPrimitive(key))
                }
            }
        }
    }
    return prettySchemaJson.encodeToString(JsonObject.serializer(), schema)
}

fun builtInSoapTemplate(nowMs: Long = 0L): NoteTemplate {
    val sections = listOf(
        TemplateSection(
            id = "soap-subjective",
            title = "Subjective",
            instructions = "Chief complaint, history of present illness, relevant past medical history, current medications, allergies, and pertinent review of systems.",
            fieldType = TemplateFieldType.PARAGRAPH,
            required = true,
        ),
        TemplateSection(
            id = "soap-objective",
            title = "Objective",
            instructions = "Vital signs, physical exam findings, lab values, or imaging results explicitly discussed during the encounter.",
            fieldType = TemplateFieldType.KEY_VALUE,
            required = true,
        ),
        TemplateSection(
            id = "soap-assessment",
            title = "Assessment",
            instructions = "Primary diagnosis or working clinical impression, key differentials, and relevant clinical reasoning.",
            fieldType = TemplateFieldType.BULLET_LIST,
            required = true,
        ),
        TemplateSection(
            id = "soap-plan",
            title = "Plan",
            instructions = "Actionable next steps: diagnostics, medications/dosages, referrals, patient education, red-flag return precautions, and follow-up timeline.",
            fieldType = TemplateFieldType.CHECKLIST,
            required = true,
        ),
    )
    return NoteTemplate(
        id = BUILT_IN_SOAP_TEMPLATE_ID,
        name = "SOAP Note",
        description = "Standard Subjective, Objective, Assessment, and Plan clinical documentation template.",
        sections = sections,
        schemaJson = buildTemplateJsonSchema(
            name = "SOAP Note",
            description = "Standard Subjective, Objective, Assessment, and Plan clinical documentation template.",
            sections = sections,
        ),
        isBuiltIn = true,
        updatedAtMs = nowMs,
    )
}

fun buildAmbientGenerationPrompt(
    template: NoteTemplate,
    transcript: String,
    defaultEncounterDate: String,
): String = buildString {
    val schema = template.schemaJson.ifBlank {
        buildTemplateJsonSchema(template.name, template.description, template.sections)
    }
    append("TEMPLATE: ").append(template.name).append("\n")
    if (template.description.isNotBlank()) {
        append("DESCRIPTION: ").append(template.description).append("\n")
    }
    append("DEFAULT ENCOUNTER DATE (use if not spoken): ").append(defaultEncounterDate).append("\n\n")
    append("REQUIRED JSON SCHEMA:\n")
    append(schema).append("\n\n")
    append("CLINICAL TRANSCRIPT:\n")
    append(transcript.trim()).append("\n\n")
    append("Return ONLY the valid JSON object matching the schema:")
}

private fun stripJsonFences(raw: String): String {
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

private fun JsonElement.asCleanString(): String = when (this) {
    is JsonPrimitive -> this.contentOrNull.orEmpty().trim()
    is JsonArray -> this.joinToString("\n") { it.asCleanString() }.trim()
    is JsonObject -> this.entries.joinToString("\n") { (k, v) -> "$k: ${v.asCleanString()}" }.trim()
}

fun parseGeneratedNoteJson(
    rawResponse: String,
    template: NoteTemplate,
    defaultEncounterDate: String,
): Result<AmbientParsedOutput> = runCatching {
    val cleaned = stripJsonFences(rawResponse)
    val root = lenientParserJson.parseToJsonElement(cleaned).jsonObject

    val noteTitle = root["note_title"]?.asCleanString()
        ?.takeIf { it.isNotBlank() }
        ?: "${template.name} — $defaultEncounterDate"

    val patientObj = root["patient_info"]?.let { runCatching { it.jsonObject }.getOrNull() }
    val patientInfo = PatientInfo(
        name = patientObj?.get("name")?.asCleanString().orEmpty(),
        ageOrDob = patientObj?.get("age_or_dob")?.asCleanString().orEmpty(),
        sexGender = patientObj?.get("sex_gender")?.asCleanString().orEmpty(),
        patientId = patientObj?.get("patient_id")?.asCleanString().orEmpty(),
        encounterDate = patientObj?.get("encounter_date")?.asCleanString()
            ?.takeIf { it.isNotBlank() }
            ?: defaultEncounterDate,
    )

    val usedKeys = mutableSetOf("note_title", "patient_info")
    val sectionValues = template.sections.mapIndexed { idx, section ->
        var key = section.jsonKey.ifBlank { "section_${idx + 1}" }
        var suffix = 2
        while (!usedKeys.add(key)) {
            key = "${section.jsonKey.ifBlank { "section_${idx + 1}" }}_$suffix"
            suffix++
        }
        val el = root[key]
            ?: root[section.title]
            ?: root.entries.firstOrNull { it.key.equals(key, ignoreCase = true) || it.key.equals(section.title, ignoreCase = true) }?.value

        when (section.fieldType) {
            TemplateFieldType.PARAGRAPH -> NoteSectionValue(
                sectionId = section.id,
                title = section.title,
                fieldType = section.fieldType,
                textValue = el?.asCleanString().orEmpty(),
            )
            TemplateFieldType.BULLET_LIST -> {
                val items = when (el) {
                    is JsonArray -> el.map { it.asCleanString() }.filter { it.isNotBlank() }
                    is JsonPrimitive -> el.contentOrNull.orEmpty()
                        .lines()
                        .map { it.trim().removePrefix("-").removePrefix("•").removePrefix("*").trim() }
                        .filter { it.isNotBlank() }
                    else -> emptyList()
                }
                NoteSectionValue(
                    sectionId = section.id,
                    title = section.title,
                    fieldType = section.fieldType,
                    listItems = items,
                )
            }
            TemplateFieldType.KEY_VALUE -> {
                val pairs = when (el) {
                    is JsonArray -> el.mapNotNull { item ->
                        val obj = runCatching { item.jsonObject }.getOrNull()
                        if (obj != null) {
                            val k = obj["key"]?.asCleanString() ?: obj.keys.firstOrNull().orEmpty()
                            val v = obj["value"]?.asCleanString() ?: obj.values.firstOrNull()?.asCleanString().orEmpty()
                            if (k.isBlank() && v.isBlank()) null else KeyValueEntry(k, v)
                        } else {
                            val txt = item.asCleanString()
                            if (txt.isBlank()) null else KeyValueEntry(txt.substringBefore(':').trim(), txt.substringAfter(':', "").trim())
                        }
                    }
                    is JsonObject -> el.entries.map { (k, v) -> KeyValueEntry(k, v.asCleanString()) }
                    is JsonPrimitive -> el.contentOrNull.orEmpty()
                        .lines()
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .map { KeyValueEntry(it.substringBefore(':').trim(), it.substringAfter(':', "").trim()) }
                    else -> emptyList()
                }
                NoteSectionValue(
                    sectionId = section.id,
                    title = section.title,
                    fieldType = section.fieldType,
                    kvPairs = pairs,
                )
            }
            TemplateFieldType.CHECKLIST -> {
                val checks = when (el) {
                    is JsonArray -> el.mapNotNull { item ->
                        val obj = runCatching { item.jsonObject }.getOrNull()
                        if (obj != null) {
                            val label = obj["label"]?.asCleanString()
                                ?: obj["text"]?.asCleanString()
                                ?: obj["item"]?.asCleanString()
                                .orEmpty()
                            val checked = obj["checked"]?.let { runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull() } ?: false
                            if (label.isBlank()) null else ChecklistEntry(label, checked)
                        } else {
                            val label = item.asCleanString()
                            if (label.isBlank()) null else ChecklistEntry(label, false)
                        }
                    }
                    is JsonPrimitive -> el.contentOrNull.orEmpty()
                        .lines()
                        .map { it.trim().removePrefix("- [x]").removePrefix("- [ ]").removePrefix("-").trim() }
                        .filter { it.isNotBlank() }
                        .map { ChecklistEntry(it, false) }
                    else -> emptyList()
                }
                NoteSectionValue(
                    sectionId = section.id,
                    title = section.title,
                    fieldType = section.fieldType,
                    checklistItems = checks,
                )
            }
        }
    }

    AmbientParsedOutput(
        title = noteTitle,
        patientInfo = patientInfo,
        sections = sectionValues,
    )
}

fun formatAmbientNoteAsMarkdown(note: AmbientNote): String = buildString {
    append("# ").append(note.title).append("\n")
    append("*Template: ").append(note.templateName).append("*\n\n")

    val p = note.patientInfo
    val headerLines = buildList {
        if (p.name.isNotBlank()) add("**Patient:** ${p.name}")
        if (p.ageOrDob.isNotBlank()) add("**Age/DOB:** ${p.ageOrDob}")
        if (p.sexGender.isNotBlank()) add("**Sex/Gender:** ${p.sexGender}")
        if (p.patientId.isNotBlank()) add("**Patient ID/MRN:** ${p.patientId}")
        if (p.encounterDate.isNotBlank()) add("**Encounter Date:** ${p.encounterDate}")
    }
    if (headerLines.isNotEmpty()) {
        append(headerLines.joinToString(" | ")).append("\n\n")
        append("---\n\n")
    }

    note.sections.forEach { section ->
        append("## ").append(section.title).append("\n")
        when (section.fieldType) {
            TemplateFieldType.PARAGRAPH -> {
                if (section.textValue.isNotBlank()) {
                    append(section.textValue.trim()).append("\n")
                } else {
                    append("_None documented_\n")
                }
            }
            TemplateFieldType.BULLET_LIST -> {
                if (section.listItems.isNotEmpty()) {
                    section.listItems.forEach { item ->
                        if (item.isNotBlank()) append("- ").append(item.trim()).append("\n")
                    }
                } else {
                    append("_None documented_\n")
                }
            }
            TemplateFieldType.KEY_VALUE -> {
                if (section.kvPairs.isNotEmpty()) {
                    section.kvPairs.forEach { kv ->
                        if (kv.key.isNotBlank() || kv.value.isNotBlank()) {
                            append("- **").append(kv.key.trim()).append(":** ").append(kv.value.trim()).append("\n")
                        }
                    }
                } else {
                    append("_None documented_\n")
                }
            }
            TemplateFieldType.CHECKLIST -> {
                if (section.checklistItems.isNotEmpty()) {
                    section.checklistItems.forEach { item ->
                        val mark = if (item.checked) "x" else " "
                        append("- [").append(mark).append("] ").append(item.label.trim()).append("\n")
                    }
                } else {
                    append("_None documented_\n")
                }
            }
        }
        append("\n")
    }
}.trimEnd()
