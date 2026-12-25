package com.buddhilive.aira

import com.buddhilive.aira.data.MockData
import com.buddhilive.aira.model.AttachedFile
import com.buddhilive.aira.model.AttachmentKind
import com.buddhilive.aira.model.ChatMessage
import com.buddhilive.aira.model.ContextCompactionState
import com.buddhilive.aira.model.ContextLengthOption
import com.buddhilive.aira.model.ContextUsageSnapshot
import com.buddhilive.aira.model.DownloadProgressSnapshot
import com.buddhilive.aira.model.MessageRole
import com.buddhilive.aira.model.buildCompactionChunks
import com.buddhilive.aira.model.buildCompactionPrompt
import com.buddhilive.aira.model.estimateConversationContextTokens
import com.buddhilive.aira.model.estimateTextTokens
import com.buddhilive.aira.model.formatBytes
import com.buddhilive.aira.model.formatDuration
import com.buddhilive.aira.model.formatEta
import com.buddhilive.aira.model.formatSpeed
import com.buddhilive.aira.model.formatTokenCount
import com.buddhilive.aira.model.messagesAfterCutoff
import com.buddhilive.aira.ui.components.MarkdownBlock
import com.buddhilive.aira.ui.components.parseMarkdownBlocks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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
}
