/**
 * AIRA Type Definitions
 *
 * Shared types for the medical chat interface including
 * retrieved sources, chat history, and journal metadata.
 */

/** A single evidence source retrieved from the RAG pipeline */
export interface RetrievedSource {
    id: string;
    title: string;
    authors: string;
    journal: string;
    year: string;
    doi: string;
    url: string;
    relevanceScore?: number;
    abstract?: string;
}

/** A stored chat session for history */
export interface ChatSession {
    id: string;
    title: string;
    createdAt: string;
    updatedAt: string;
    messageCount: number;
}

/** Journal index status */
export interface JournalStatus {
    name: string;
    articlesIndexed: number;
    lastCrawledAt: string;
    color: string;
}

/** Citation parsed from assistant response text */
export interface ParsedCitation {
    index: number;
    author: string;
    journal: string;
    year: string;
    doi: string;
    fullText: string;
}
