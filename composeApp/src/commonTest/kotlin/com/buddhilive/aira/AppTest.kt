package com.buddhilive.aira

import com.buddhilive.aira.data.MockData
import com.buddhilive.aira.model.AmbientNote
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.AttachmentKind
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.ContextCompactionState
import com.buddhilive.aira.model.ContextLengthOption
import com.buddhilive.aira.model.ContextUsageSnapshot
import com.buddhilive.aira.model.DownloadProgressSnapshot
import com.buddhilive.aira.model.GpuInfo
import com.buddhilive.aira.model.InferenceBackend
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.SystemHardwareInfo
import com.buddhilive.aira.model.buildCompactionChunks
import com.buddhilive.aira.model.buildCompactionPrompt
import com.buddhilive.aira.model.builtInSoapTemplate
import com.buddhilive.aira.model.estimateConversationContextTokens
import com.buddhilive.aira.model.estimateTextTokens
import com.buddhilive.aira.model.evaluateSystemFeasibility
import com.buddhilive.aira.model.formatAmbientNoteAsMarkdown
import com.buddhilive.aira.model.formatBytes
import com.buddhilive.aira.model.formatDuration
import com.buddhilive.aira.model.formatEta
import com.buddhilive.aira.model.formatSpeed
import com.buddhilive.aira.model.formatTokenCount
import com.buddhilive.aira.model.messagesAfterCutoff
import com.buddhilive.aira.model.parseGeneratedNoteJson
import com.buddhilive.aira.ui.components.MarkdownBlock
import com.buddhilive.aira.ui.components.parseMarkdownBlocks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppTest {
    @Test
    fun platformInfoIsPopulated() {
        val platform = getPlatform()
        assertTrue(platform.name.isNotBlank(), "Platform name should not be blank")
        assertTrue(platform.architecture.isNotBlank(), "Architecture should not be blank")
        assertTrue(platform.runtimeVersion.isNotBlank(), "Runtime version should not be blank")
    }

    @Test
    fun markdownParserHandlesHeadingsCodeAndTables() {
        val sample = """
            ## Title

            | A | B |
            | --- | --- |
            | 1 | 2 |

            ```python
            print("hello")
            ```

            - Item one
            > Note
        """.trimIndent()

        val blocks = parseMarkdownBlocks(sample)
        assertIs<MarkdownBlock.Heading>(blocks[0])
        assertEquals(2, (blocks[0] as MarkdownBlock.Heading).level)
        assertIs<MarkdownBlock.Table>(blocks[1])
        assertEquals(listOf("A", "B"), (blocks[1] as MarkdownBlock.Table).headers)
        assertIs<MarkdownBlock.CodeBlock>(blocks[2])
        assertEquals("python", (blocks[2] as MarkdownBlock.CodeBlock).language)
        assertIs<MarkdownBlock.BulletItem>(blocks[3])
        assertIs<MarkdownBlock.Blockquote>(blocks[4])
    }

    @Test
    fun initialConversationsAreSeeded() {
        val conversations = MockData.initialConversations()
        assertTrue(conversations.size >= 3, "Expected at least 3 seeded conversations")
        assertTrue(conversations.all { it.messages.isNotEmpty() })
    }

    @Test
    fun downloadFormattingProducesExpectedLabels() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("512 B", formatBytes(512L))
        assertEquals("1.5 KB", formatBytes(1536L))
        assertEquals("2.5 MB", formatBytes((2.5 * 1024 * 1024).toLong()))
        assertEquals("2.6 GB", formatBytes((2.6 * 1024 * 1024 * 1024).toLong()))

        assertEquals("—", formatSpeed(0.0))
        assertEquals("10.0 MB/s", formatSpeed(10.0 * 1024 * 1024))

        assertEquals("Calculating…", formatEta(null))
        assertEquals("45s", formatEta(45L))
        assertEquals("2m 05s", formatEta(125L))
        assertEquals("1h 05m", formatEta(3900L))
    }

    @Test
    fun downloadProgressSnapshotClampsFraction() {
        val half = DownloadProgressSnapshot(bytesDownloaded = 50L, totalBytes = 100L, bytesPerSecond = 10.0, etaSeconds = 5L)
        assertEquals(0.5f, half.fraction)

        val unknownTotal = DownloadProgressSnapshot(bytesDownloaded = 50L, totalBytes = 0L, bytesPerSecond = 10.0, etaSeconds = null)
        assertEquals(0f, unknownTotal.fraction)

        val over = DownloadProgressSnapshot(bytesDownloaded = 150L, totalBytes = 100L, bytesPerSecond = 10.0, etaSeconds = 0L)
        assertEquals(1f, over.fraction)
    }

    @Test
    fun litertLmModelsDirPointsToExpectedLocation() {
        val dir = getLitertLmModelsDir().replace('\\', '/')
        assertTrue(
            dir.endsWith("/.litert-lm/models/medgemma-2-e4b-it.litertlm"),
            "Expected LiteRT-LM models directory to end with /.litert-lm/models/medgemma-2-e4b-it.litertlm, got: $dir",
        )
    }

    @Test
    fun durationFormattingAndContextLengthMapping() {
        assertEquals("Audio", formatDuration(null))
        assertEquals("0:12", formatDuration(12.2))
        assertEquals("1:05", formatDuration(65.0))

        assertEquals(ContextLengthOption.CTX_4K, ContextLengthOption.fromTokens(4096))
        assertEquals(ContextLengthOption.CTX_8K, ContextLengthOption.fromTokens(8192))
        assertEquals(ContextLengthOption.CTX_16K, ContextLengthOption.fromTokens(16384))
        assertEquals(ContextLengthOption.CTX_32K, ContextLengthOption.fromTokens(32768))
        assertEquals(ContextLengthOption.CTX_8K, ContextLengthOption.fromTokens(999))
    }

    @Test
    fun contextUsageThresholdsAndFormatting() {
        val normal = ContextUsageSnapshot(usedTokens = 2048, limitTokens = 8192, isExact = true)
        assertEquals(25, normal.percent)
        assertTrue(!normal.isWarning && !normal.isCritical && !normal.isOverLimit)

        val warning = ContextUsageSnapshot(usedTokens = 4500, limitTokens = 8192, isExact = false)
        assertTrue(warning.isWarning && !warning.isCritical && !warning.isOverLimit)

        val critical = ContextUsageSnapshot(usedTokens = 6200, limitTokens = 8192, isExact = true)
        assertTrue(critical.isCritical && !critical.isOverLimit)

        val over = ContextUsageSnapshot(usedTokens = 9000, limitTokens = 8192, isExact = false)
        assertTrue(over.isCritical && over.isOverLimit)
        assertEquals(1f, over.fraction)

        assertEquals("0", formatTokenCount(0))
        assertEquals("512", formatTokenCount(512))
        assertEquals("4,210", formatTokenCount(4210))
    }

    @Test
    fun contextCompactionEstimatorSlicesAndChunksSafely() {
        assertEquals(0, estimateTextTokens(""))
        assertEquals(1, estimateTextTokens("hi"))

        val m1 = ChatMessage(
            id = "m1",
            role = MessageRole.USER,
            content = "A".repeat(400),
            timestampMs = 1L,
            attachments = listOf(AttachedFile(id = "a1", name = "xray.png", kind = AttachmentKind.IMAGE)),
        )
        val m2 = ChatMessage(id = "m2", role = MessageRole.ASSISTANT, content = "B".repeat(400), timestampMs = 2L)
        val m3 = ChatMessage(id = "m3", role = MessageRole.USER, content = "Follow up", timestampMs = 3L)
        val m4 = ChatMessage(id = "m4", role = MessageRole.ASSISTANT, content = "Answer", timestampMs = 4L)
        val messages = listOf(m1, m2, m3, m4)

        val afterM2 = messagesAfterCutoff(messages, "m2")
        assertEquals(listOf("m3", "m4"), afterM2.map { it.id })
        assertEquals(4, messagesAfterCutoff(messages, "missing").size)

        val compaction = ContextCompactionState(
            summary = "Short summary",
            cutoffMessageId = "m2",
            compactedAtMs = 10L,
            summaryTokens = 20,
        )
        val fullTokens = estimateConversationContextTokens("sys", null, messages)
        val compactedTokens = estimateConversationContextTokens("sys", compaction, messages)
        assertTrue(compactedTokens < fullTokens, "Compacted tokens ($compactedTokens) should be less than full ($fullTokens)")

        val chunks = buildCompactionChunks(
            messages = List(10) { i ->
                ChatMessage(id = "c$i", role = if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT, content = "X".repeat(1200), timestampMs = i.toLong())
            },
            existingSummary = null,
            chunkTokenBudget = 800,
        )
        assertTrue(chunks.size > 1, "Oversized history should split into multiple chunks")

        val prompt = buildCompactionPrompt(previousSummary = "Prior facts.", chunk = listOf(m1))
        assertTrue(prompt.contains("EXISTING SUMMARY:"))
        assertTrue(prompt.contains("[Image: xray.png]"))
    }

    @Test
    fun systemFeasibilityEvaluatesDedicatedGpuAndCpuTiers() {
        val gb = 1024L * 1024L * 1024L

        // Dedicated 8 GB VRAM GPU with 32 GB RAM and Windows DXC present
        val midGpu = evaluateSystemFeasibility(
            SystemHardwareInfo(
                osName = "Windows 11",
                architecture = "amd64",
                totalRamBytes = 32L * gb,
                availableRamBytes = 16L * gb,
                gpu = GpuInfo(name = "RTX 4060", vramBytes = 8L * gb, isDiscrete = true),
                windowsDxcAvailable = true,
            ),
        )
        assertTrue(midGpu.gpuBackendFeasible)
        assertEquals(ContextLengthOption.CTX_8K, midGpu.maxContextOption(InferenceBackend.GPU))
        assertEquals(ContextLengthOption.CTX_8K, midGpu.maxContextOption(InferenceBackend.AUTO))
        assertEquals(ContextLengthOption.CTX_32K, midGpu.maxContextOption(InferenceBackend.CPU))
        assertEquals(8192, midGpu.clampContextTokens(32768, InferenceBackend.GPU))
        assertEquals(32768, midGpu.clampContextTokens(32768, InferenceBackend.CPU))
        assertNull(midGpu.lowFreeRamWarning(InferenceBackend.CPU))

        // Windows DXC missing disables GPU backend even with 16 GB VRAM
        val noDxc = evaluateSystemFeasibility(
            SystemHardwareInfo(
                osName = "Windows 11",
                architecture = "amd64",
                totalRamBytes = 16L * gb,
                availableRamBytes = 2L * gb,
                gpu = GpuInfo(name = "RTX 4080", vramBytes = 16L * gb, isDiscrete = true),
                windowsDxcAvailable = false,
            ),
        )
        assertFalse(noDxc.gpuBackendFeasible)
        assertFalse(noDxc.isBackendFeasible(InferenceBackend.GPU))
        assertTrue(noDxc.isBackendFeasible(InferenceBackend.AUTO))
        assertTrue(noDxc.isBackendFeasible(InferenceBackend.CPU))
        assertEquals(InferenceBackend.AUTO, noDxc.clampBackend(InferenceBackend.GPU))
        assertEquals(ContextLengthOption.CTX_16K, noDxc.maxContextOption(InferenceBackend.AUTO))
        assertNotNull(noDxc.lowFreeRamWarning(InferenceBackend.CPU))

        // Unknown hardware falls back conservatively
        val unknown = evaluateSystemFeasibility(
            SystemHardwareInfo(
                osName = "Linux",
                architecture = "amd64",
                totalRamBytes = null,
                availableRamBytes = null,
                gpu = null,
            ),
        )
        assertFalse(unknown.gpuBackendFeasible)
        assertEquals(ContextLengthOption.CTX_4K, unknown.maxContextOption(InferenceBackend.CPU))
        assertEquals(4096, unknown.clampContextTokens(16384, InferenceBackend.CPU))

        // Apple Silicon unified memory 24 GB -> GPU feasible, up to 16K
        val apple = evaluateSystemFeasibility(
            SystemHardwareInfo(
                osName = "Mac OS X",
                architecture = "aarch64",
                totalRamBytes = 24L * gb,
                availableRamBytes = 14L * gb,
                gpu = GpuInfo(name = "Apple M3 Pro", vramBytes = 24L * gb, isUnifiedMemory = true),
                isAppleSilicon = true,
            ),
        )
        assertTrue(apple.gpuBackendFeasible)
        assertEquals(ContextLengthOption.CTX_16K, apple.maxContextOption(InferenceBackend.GPU))
    }

    @Test
    fun ambientSoapSchemaParsingAndMarkdownFormatting() {
        val soap = builtInSoapTemplate(nowMs = 100L)
        assertTrue(soap.isBuiltIn)
        assertEquals(4, soap.sections.size)
        assertTrue(soap.schemaJson.contains("\"patient_info\""))
        assertTrue(soap.schemaJson.contains("\"subjective\""))
        assertTrue(soap.schemaJson.contains("\"plan\""))

        val rawModelOutput = """
            ```json
            {
              "note_title": "Acute Bronchitis Follow-up",
              "patient_info": {
                "name": "Jane Doe",
                "age_or_dob": "42",
                "sex_gender": "Female",
                "patient_id": "MRN-1042",
                "encounter_date": ""
              },
              "subjective": "Persistent dry cough for 5 days.",
              "objective": [{"key": "BP", "value": "120/78"}],
              "assessment": ["Viral acute bronchitis"],
              "plan": [{"label": "Rest and hydration", "checked": false}]
            }
            ```
        """.trimIndent()

        val parsed = parseGeneratedNoteJson(rawModelOutput, soap, "2026-12-26").getOrThrow()
        assertEquals("Acute Bronchitis Follow-up", parsed.title)
        assertEquals("Jane Doe", parsed.patientInfo.name)
        assertEquals("2026-12-26", parsed.patientInfo.encounterDate)
        assertEquals("Persistent dry cough for 5 days.", parsed.sections[0].textValue)
        assertEquals("BP", parsed.sections[1].kvPairs.first().key)
        assertEquals("Viral acute bronchitis", parsed.sections[2].listItems.first())
        assertEquals("Rest and hydration", parsed.sections[3].checklistItems.first().label)

        val md = formatAmbientNoteAsMarkdown(
            AmbientNote(
                id = "n1",
                title = parsed.title,
                templateId = soap.id,
                templateName = soap.name,
                patientInfo = parsed.patientInfo,
                sections = parsed.sections,
                rawTranscript = "Sample transcript",
            ),
        )
        assertTrue(md.contains("# Acute Bronchitis Follow-up"))
        assertTrue(md.contains("**Patient:** Jane Doe"))
        assertTrue(md.contains("## Subjective"))
        assertTrue(md.contains("- **BP:** 120/78"))
        assertTrue(md.contains("- [ ] Rest and hydration"))
    }
}
