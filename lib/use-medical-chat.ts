/**
 * useMedicalChat — Custom hook for AIRA's medical chat
 *
 * Wraps AI SDK v6's useChat with:
 * - MedEvidence transport (SSE via /api/chat proxy)
 * - Citation extraction from assistant responses
 * - Source tracking state
 */

"use client";

import { useChat } from "@ai-sdk/react";
import { useCallback, useState } from "react";

import { medEvidenceTransport } from "@/lib/langgraph-transport";
import type { RetrievedSource, ParsedCitation } from "@/lib/types";

/**
 * Parse citation patterns from assistant response text.
 * Matches patterns like: [Author et al., Journal Name, 2024, DOI:10.xxxx/yyyy]
 */
function parseCitations(text: string): ParsedCitation[] {
    const citationRegex =
        /\[([^\]]*?et\s+al\.?),\s*([^,\]]+),\s*(\d{4}),\s*(?:DOI:\s*)?(\S+?)\]/gi;
    const citations: ParsedCitation[] = [];
    let match: RegExpExecArray | null;
    let index = 1;

    while ((match = citationRegex.exec(text)) !== null) {
        citations.push({
            index: index++,
            author: match[1].trim(),
            journal: match[2].trim(),
            year: match[3].trim(),
            doi: match[4].trim().replace(/\]$/, ""),
            fullText: match[0],
        });
    }

    return citations;
}

/**
 * Convert a parsed citation to a RetrievedSource for display.
 */
function citationToSource(citation: ParsedCitation): RetrievedSource {
    const doiClean = citation.doi.replace(/^doi:/i, "").trim();
    return {
        id: `source-${citation.index}`,
        title: `${citation.author} — ${citation.journal} (${citation.year})`,
        authors: citation.author,
        journal: citation.journal,
        year: citation.year,
        doi: doiClean,
        url: doiClean.startsWith("http")
            ? doiClean
            : `https://doi.org/${doiClean}`,
    };
}

export function useMedicalChat() {
    const [sources, setSources] = useState<RetrievedSource[]>([]);

    const chat = useChat({
        transport: medEvidenceTransport,
        onFinish: ({ message }) => {
            // Extract citations from the completed assistant message
            const textContent = message.parts
                ?.filter((p) => p.type === "text")
                .map((p) => p.text)
                .join("");

            if (textContent) {
                const citations = parseCitations(textContent);
                if (citations.length > 0) {
                    setSources(citations.map(citationToSource));
                }
            }
        },
        onError: (error) => {
            console.error("[AIRA] Chat error:", error);
        },
    });

    const clearSources = useCallback(() => {
        setSources([]);
    }, []);

    return {
        messages: chat.messages,
        sendMessage: chat.sendMessage,
        status: chat.status,
        error: chat.error,
        stop: chat.stop,
        sources,
        clearSources,
    };
}
