/**
 * MedEvidence Chat Transport
 *
 * Custom ChatTransport for Vercel AI SDK v6 that connects to
 * the FastAPI backend's OpenAI-compatible SSE endpoint via
 * our Next.js proxy route at /api/chat.
 *
 * The TextStreamChatTransport parses the SSE text delta stream
 * natively — no LangChain bridge needed on the frontend since
 * the backend already emits standard OpenAI-compatible SSE.
 */

import { TextStreamChatTransport } from "ai";

export const medEvidenceTransport = new TextStreamChatTransport({
    api: "/api/chat",
    headers: {
        "Content-Type": "application/json",
    },
});
