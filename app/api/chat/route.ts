import { streamText, UIMessage, convertToModelMessages, embed, createUIMessageStream, createUIMessageStreamResponse } from "ai";
import { createOpenAICompatible } from '@ai-sdk/openai-compatible';

// Allow streaming responses up to 60 seconds (embedding + retrieval + generation)
export const maxDuration = 60;

const BACKEND_URL = "http://localhost:8888";
const QUERY_INSTRUCTION = "Given a clinical question, retrieve relevant peer-reviewed evidence to answer it";

const lmstudio = createOpenAICompatible({
    name: 'lmstudio',
    baseURL: 'http://localhost:1234/v1',
});

interface ChromaSearchResult {
    document: string;
    metadata: {
        pmid?: string;
        title?: string;
        journal?: string;
        year?: string;
        pub_type?: string;
        authors?: string;
        doi?: string;
        pubmed_url?: string;
        mesh_terms?: string;
        [key: string]: unknown;
    };
    distance: number;
}

interface ChromaSearchResponse {
    results: ChromaSearchResult[];
    total: number;
}

interface RetrievalResult {
    context: string;
    sources: ChromaSearchResult[];
}

/**
 * Retrieve relevant documents from ChromaDB using the embedding model.
 * 
 * Uses LM Studio's Qwen3-Embedding-Medical-0.6B-GGUF model to generate
 * query embeddings, then searches the Python backend's ChromaDB collection.
 */
async function retrieveContext(query: string): Promise<RetrievalResult | null> {
    try {
        // Format query with instruction prefix (required by Qwen3-Embedding)
        const formattedQuery = `Instruct: ${QUERY_INSTRUCTION}\nQuery:${query}`;

        // Generate embedding via LM Studio
        const { embedding } = await embed({
            model: lmstudio.textEmbeddingModel('mradermacher/Qwen3-Embedding-Medical-0.6B-GGUF'),
            value: formattedQuery,
        });

        // Search ChromaDB via Python backend
        const searchResponse = await fetch(`${BACKEND_URL}/api/chroma/search`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
                query_embeddings: embedding,
                n_results: 5,
            }),
        });

        if (!searchResponse.ok) {
            const error = await searchResponse.json().catch(() => ({}));
            console.error("[RAG] ChromaDB search failed:", error);
            return null;
        }

        const data: ChromaSearchResponse = await searchResponse.json();

        if (!data.results || data.results.length === 0) {
            return null;
        }

        // Build structured context from retrieved documents
        const contextParts = data.results.map((result, index) => {
            const meta = result.metadata;
            const citation = [
                meta.title,
                meta.authors,
                meta.journal && meta.year ? `${meta.journal}, ${meta.year}` : null,
                meta.pub_type ? `[${meta.pub_type}]` : null,
                meta.pmid ? `PMID: ${meta.pmid}` : null,
            ].filter(Boolean).join(". ");

            return `[Source ${index + 1}] ${citation}\n${result.document}`;
        });

        return {
            context: contextParts.join("\n\n---\n\n"),
            sources: data.results,
        };

    } catch (error) {
        console.error("[RAG] Retrieval failed:", error instanceof Error ? error.message : error);
        return null;
    }
}

const BASE_SYSTEM_PROMPT = `You are AIRA (AI Research Assistant), a medical AI assistant powered by MedGemma. You provide evidence-based medical information to healthcare professionals. Always be accurate, cite sources when available, and note limitations of the evidence.`;

const RAG_SYSTEM_PROMPT = `You are AIRA (AI Research Assistant), a medical AI assistant powered by MedGemma. You provide evidence-based medical information to healthcare professionals.

IMPORTANT INSTRUCTIONS:
- You have been provided with relevant peer-reviewed medical literature from PubMed below.
- Base your answers primarily on the provided evidence sources.
- Cite the source numbers [Source N] when referencing specific findings.
- If the provided sources don't fully address the question, say so and provide your general knowledge as a supplement.
- Always note the study type (e.g., meta-analysis, RCT, systematic review) when citing evidence.
- Be precise about what the evidence shows vs. what is your interpretation.

RETRIEVED EVIDENCE:
`;

export async function POST(req: Request) {
    const {
        messages,
        useKnowledgeBase,
    }: {
        messages: UIMessage[];
        useKnowledgeBase?: boolean;
    } = await req.json();

    let systemPrompt = BASE_SYSTEM_PROMPT;
    let retrievedSources: ChromaSearchResult[] = [];

    // If knowledge base is enabled, retrieve context
    if (useKnowledgeBase) {
        // Extract the latest user message for retrieval
        const lastUserMessage = [...messages]
            .reverse()
            .find(m => m.role === "user");

        if (lastUserMessage) {
            // Extract text from message parts
            const queryText = lastUserMessage.parts
                ?.filter((p): p is { type: "text"; text: string } => p.type === "text")
                .map(p => p.text)
                .join(" ") || "";

            if (queryText.trim()) {
                const retrieval = await retrieveContext(queryText);

                if (retrieval) {
                    systemPrompt = RAG_SYSTEM_PROMPT + retrieval.context;
                    retrievedSources = retrieval.sources;
                } else {
                    // Fallback: use base prompt with a note about retrieval failure
                    systemPrompt = BASE_SYSTEM_PROMPT + "\n\nNote: Knowledge base retrieval was attempted but returned no results. Answer based on your general medical knowledge.";
                }
            }
        }
    }

    const result = streamText({
        model: lmstudio('medgemma-1.5-4b-it'),
        messages: await convertToModelMessages(messages),
        system: systemPrompt,
    });

    // If we have retrieved sources, inject them as source-url parts
    // using createUIMessageStream so the Sources component can render them
    if (retrievedSources.length > 0) {
        const stream = createUIMessageStream({
            execute: ({ writer }) => {
                // Write source-url parts for each retrieved PubMed document
                for (const source of retrievedSources) {
                    const meta = source.metadata;
                    const url = meta.pubmed_url || (meta.pmid ? `https://pubmed.ncbi.nlm.nih.gov/${meta.pmid}/` : undefined);
                    const title = meta.title || `PMID: ${meta.pmid || 'Unknown'}`;

                    if (url) {
                        writer.write({
                            type: 'source-url',
                            sourceId: meta.pmid || `source-${Math.random().toString(36).slice(2)}`,
                            url,
                            title,
                        });
                    }
                }

                // Merge the LLM text stream
                writer.merge(result.toUIMessageStream({
                    sendSources: false,
                    sendReasoning: true,
                }));
            },
        });

        return createUIMessageStreamResponse({ stream });
    }

    // No sources — regular stream response
    return result.toUIMessageStreamResponse({
        sendSources: true,
        sendReasoning: true,
    });
}
