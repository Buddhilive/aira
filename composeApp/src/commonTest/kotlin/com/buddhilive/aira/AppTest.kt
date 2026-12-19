package com.buddhilive.aira

import com.buddhilive.aira.data.MockData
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
}
