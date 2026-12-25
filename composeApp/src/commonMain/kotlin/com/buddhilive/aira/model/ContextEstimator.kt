package com.buddhilive.aira.model

import kotlin.math.ceil

private const val IMAGE_TOKEN_ESTIMATE = 258
private const val AUDIO_TOKENS_PER_SECOND = 32
private const val AUDIO_FALLBACK_TOKEN_ESTIMATE = 512
private const val MESSAGE_OVERHEAD_TOKENS = 6
private const val SYSTEM_PROMPT_OVERHEAD_TOKENS = 12
private const val COMPACTION_WRAPPER_OVERHEAD_TOKENS = 32
private const val CHARS_PER_TOKEN_ESTIMATE = 4.0

fun estimateTextTokens(text: String): Int {
    if (text.isBlank()) return 0
    return ceil(text.length / CHARS_PER_TOKEN_ESTIMATE).toInt().coerceAtLeast(1)
}

fun estimateMessageTokens(message: ChatMessage): Int {
    var tokens = MESSAGE_OVERHEAD_TOKENS + estimateTextTokens(message.content)
    for (att in message.attachments) {
        tokens += when (att.kind) {
            AttachmentKind.IMAGE -> IMAGE_TOKEN_ESTIMATE
            AttachmentKind.AUDIO -> {
                val dur = att.durationSeconds
                if (dur != null && dur > 0.0) {
                    ceil(dur * AUDIO_TOKENS_PER_SECOND).toInt().coerceAtLeast(64)
                } else {
                    AUDIO_FALLBACK_TOKEN_ESTIMATE
                }
            }
        }
    }
    return tokens
}

fun messagesAfterCutoff(
    messages: List<ChatMessage>,
    cutoffMessageId: String?,
): List<ChatMessage> {
    if (cutoffMessageId == null) return messages
    val cutoffIdx = messages.indexOfFirst { it.id == cutoffMessageId }
    if (cutoffIdx == -1) return messages
    return if (cutoffIdx + 1 < messages.size) {
        messages.subList(cutoffIdx + 1, messages.size)
    } else {
        emptyList()
    }
}

fun estimateConversationContextTokens(
    systemPrompt: String,
    compaction: ContextCompactionState?,
    messages: List<ChatMessage>,
): Int {
    var total = SYSTEM_PROMPT_OVERHEAD_TOKENS + estimateTextTokens(systemPrompt)
    val cutoffValid = compaction != null && messages.any { it.id == compaction.cutoffMessageId }
    if (compaction != null && cutoffValid) {
        val summaryTokens = if (compaction.summaryTokens > 0) {
            compaction.summaryTokens
        } else {
            estimateTextTokens(compaction.summary)
        }
        total += summaryTokens + COMPACTION_WRAPPER_OVERHEAD_TOKENS
    }

    val activeMessages = if (cutoffValid) {
        messagesAfterCutoff(messages, compaction.cutoffMessageId)
    } else {
        messages
    }

    for (msg in activeMessages) {
        if (msg.role == MessageRole.ASSISTANT && (msg.error != null || msg.content.isBlank())) {
            continue
        }
        total += estimateMessageTokens(msg)
    }
    return total
}

fun formatMessageForCompaction(message: ChatMessage): String {
    val roleLabel = when (message.role) {
        MessageRole.USER -> "User"
        MessageRole.ASSISTANT -> "Assistant"
    }
    val sb = StringBuilder()
    sb.append(roleLabel).append(": ")
    if (message.attachments.isNotEmpty()) {
        val attDescriptions = message.attachments.joinToString(", ") { att ->
            when (att.kind) {
                AttachmentKind.IMAGE -> "[Image: ${att.name}]"
                AttachmentKind.AUDIO -> {
                    val dur = att.durationSeconds?.let { " (${formatDuration(it)})" }.orEmpty()
                    "[Audio: ${att.name}$dur]"
                }
            }
        }
        sb.append(attDescriptions)
        if (message.content.isNotBlank()) sb.append("\n")
    }
    if (message.content.isNotBlank()) {
        sb.append(message.content.trim())
    }
    return sb.toString()
}

fun buildCompactionChunks(
    messages: List<ChatMessage>,
    existingSummary: String?,
    chunkTokenBudget: Int,
): List<List<ChatMessage>> {
    val usableMessages = messages.filter { msg ->
        if (msg.role == MessageRole.ASSISTANT) {
            msg.error == null && msg.content.isNotBlank()
        } else {
            msg.content.isNotBlank() || msg.attachments.isNotEmpty()
        }
    }
    if (usableMessages.isEmpty()) return emptyList()

    val safeBudget = chunkTokenBudget.coerceAtLeast(512)
    val promptOverhead = estimateTextTokens(COMPACTION_SYSTEM_PROMPT) + 128
    val chunks = mutableListOf<List<ChatMessage>>()
    var currentChunk = mutableListOf<ChatMessage>()
    var currentTokens = promptOverhead + estimateTextTokens(existingSummary.orEmpty())

    for (msg in usableMessages) {
        val msgTokens = estimateTextTokens(formatMessageForCompaction(msg)) + 4
        if (currentChunk.isNotEmpty() && currentTokens + msgTokens > safeBudget) {
            chunks += currentChunk
            currentChunk = mutableListOf()
            // Subsequent chunks roll forward using a bounded summary reserve
            currentTokens = promptOverhead + (safeBudget / 5)
        }
        currentChunk += msg
        currentTokens += msgTokens
    }

    if (currentChunk.isNotEmpty()) {
        chunks += currentChunk
    }
    return chunks
}

fun buildCompactionPrompt(
    previousSummary: String?,
    chunk: List<ChatMessage>,
    maxMessageChars: Int = 8000,
): String {
    val sb = StringBuilder()
    if (!previousSummary.isNullOrBlank()) {
        sb.append("EXISTING SUMMARY:\n")
        sb.append(previousSummary.trim())
        sb.append("\n\nNEW CONVERSATION TURNS TO MERGE:\n")
    } else {
        sb.append("CONVERSATION TO SUMMARIZE:\n")
    }

    for (msg in chunk) {
        val formatted = formatMessageForCompaction(msg)
        val clipped = if (formatted.length > maxMessageChars) {
            formatted.take(maxMessageChars) + " [truncated]"
        } else {
            formatted
        }
        sb.append(clipped).append("\n\n")
    }

    sb.append("Write the updated concise summary:")
    return sb.toString()
}

fun formatTokenCount(tokens: Int): String {
    val safe = tokens.coerceAtLeast(0)
    return if (safe >= 1000) {
        val whole = safe / 1000
        val rem = safe % 1000
        "$whole,${rem.toString().padStart(3, '0')}"
    } else {
        safe.toString()
    }
}
