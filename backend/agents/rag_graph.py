"""
LangGraph RAG agent for medical literature Q&A.

Implements a 6-node Retrieve-Augment-Generate pipeline:
    [START] → query_analyzer → retriever → reranker
           → citation_builder → answer_generator → safety_checker → [END]

Usage:
    from agents.rag_graph import medical_rag_app, stream_rag_response

    # Non-streaming
    result = await medical_rag_app.ainvoke({"query": "...", "messages": []})

    # Streaming
    async for token in stream_rag_response("clinical question?", chat_history=[]):
        print(token, end="")
"""

from __future__ import annotations

import logging
import re
from typing import Any, AsyncGenerator, TypedDict

from langchain_core.messages import AIMessage, BaseMessage, HumanMessage
from langgraph.graph import END, START, StateGraph

from services.embedder import RetrievedChunk, hybrid_search
from services.medgemma import MEDICAL_SYSTEM_PROMPT, async_stream_chat, chat_completion

logger = logging.getLogger(__name__)

# ── Cross-Encoder singleton (lazy loaded) ───────────────────────────────────

_cross_encoder = None
CROSS_ENCODER_MODEL = "cross-encoder/ms-marco-MiniLM-L-6-v2"


def _get_cross_encoder():
    """Lazy-load the cross-encoder model for reranking."""
    global _cross_encoder
    if _cross_encoder is None:
        from sentence_transformers import CrossEncoder

        logger.info("Loading cross-encoder model: %s", CROSS_ENCODER_MODEL)
        _cross_encoder = CrossEncoder(CROSS_ENCODER_MODEL)
        logger.info("Cross-encoder model loaded successfully")
    return _cross_encoder


# ── Medical entity patterns ─────────────────────────────────────────────────

_QUERY_TYPE_PATTERNS: dict[str, list[str]] = {
    "drug_query": [
        r"\b(?:drug|medication|pharma|dose|dosage|prescription|adverse|side.?effect|"
        r"contraindication|interaction|generic|brand)\b",
    ],
    "diagnosis": [
        r"\b(?:diagnos|differential|symptom|sign|present|patholog|histolog|"
        r"radiolog|imaging|lab.?result|biomarker|staging)\b",
    ],
    "clinical_question": [
        r"\b(?:treatment|therapy|manage|guideline|protocol|prognosis|outcome|"
        r"surviv|mortalit|morbid|prevent|screen|recommend|evidence|trial|"
        r"meta.?analysis|systematic.?review|cohort|randomized|rct)\b",
    ],
}

_ENTITY_PATTERN = re.compile(
    r"\b("
    r"(?:diabetes|hypertension|cancer|tumor|carcinoma|melanoma|lymphoma|leukemia|"
    r"asthma|copd|pneumonia|tuberculosis|hiv|aids|covid|sars|influenza|malaria|"
    r"hepatitis|cirrhosis|stroke|infarction|thrombosis|embolism|aneurysm|"
    r"alzheimer|parkinson|epilepsy|sclerosis|arthritis|lupus|psoriasis|eczema|"
    r"depression|anxiety|schizophrenia|bipolar|obesity|anemia|sepsis|meningitis|"
    r"insulin|metformin|aspirin|warfarin|heparin|statin|lisinopril|amlodipine|"
    r"omeprazole|amoxicillin|azithromycin|ibuprofen|acetaminophen|prednisone|"
    r"chemotherapy|immunotherapy|radiotherapy|surgery|biopsy|endoscopy|"
    r"echocardiogram|mri|ct.?scan|x.?ray|ultrasound|"
    r"hemoglobin|creatinine|troponin|bilirubin|glucose|cholesterol|hba1c)"
    r")\b",
    re.IGNORECASE,
)


# ── State schema ────────────────────────────────────────────────────────────


class RAGState(TypedDict, total=False):
    """State flowing through the RAG graph."""

    messages: list[BaseMessage]
    query: str
    query_type: str
    medical_entities: list[str]
    retrieved_chunks: list[RetrievedChunk]
    reranked_chunks: list[RetrievedChunk]
    citations: list[str]
    final_answer: str
    safety_ok: bool
    temperature: float
    max_tokens: int | None
    chat_history: list[dict[str, str]]


# ── Node implementations ───────────────────────────────────────────────────


def query_analyzer(state: RAGState) -> dict[str, Any]:
    """
    Classify the query type and extract medical entities.

    Query types: clinical_question, drug_query, diagnosis, general.
    Medical entities are extracted via pattern matching against a curated
    dictionary of conditions, drugs, and procedures.
    """
    query = state["query"].lower()

    # Classify query type by pattern matching
    query_type = "general"
    for qtype, patterns in _QUERY_TYPE_PATTERNS.items():
        for pattern in patterns:
            if re.search(pattern, query, re.IGNORECASE):
                query_type = qtype
                break
        if query_type != "general":
            break

    # Extract medical entities
    entities = list({m.group(0).lower() for m in _ENTITY_PATTERN.finditer(query)})

    logger.info(
        "Query analyzed: type=%s, entities=%s, query='%s'",
        query_type,
        entities,
        state["query"][:80],
    )

    return {"query_type": query_type, "medical_entities": entities}


def retriever(state: RAGState) -> dict[str, Any]:
    """
    Retrieve relevant passages using hybrid search (semantic + BM25).

    Uses the original query; fetches up to 15 candidates for reranking.
    """
    query = state["query"]
    chunks = hybrid_search(query=query, n_results=15)
    logger.info("Retrieved %d chunks for query: '%s'", len(chunks), query[:80])
    return {"retrieved_chunks": chunks}


def reranker(state: RAGState) -> dict[str, Any]:
    """
    Rerank retrieved chunks using a cross-encoder model.

    Uses cross-encoder/ms-marco-MiniLM-L-6-v2 to compute more accurate
    relevance scores, then returns the top 5 chunks.
    """
    chunks = state.get("retrieved_chunks", [])
    query = state["query"]

    if not chunks:
        logger.warning("No chunks to rerank")
        return {"reranked_chunks": []}

    try:
        encoder = _get_cross_encoder()

        # Build query-document pairs for cross-encoder scoring
        pairs = [[query, chunk.text] for chunk in chunks]
        scores = encoder.predict(pairs)

        # Attach cross-encoder scores and sort
        scored = sorted(
            zip(scores, chunks), key=lambda x: x[0], reverse=True
        )

        reranked = [
            RetrievedChunk(
                text=chunk.text,
                score=round(float(score), 4),
                metadata=chunk.metadata,
                citation=chunk.citation,
            )
            for score, chunk in scored[:5]
        ]

        logger.info(
            "Reranked %d → %d chunks (top score: %.4f)",
            len(chunks),
            len(reranked),
            reranked[0].score if reranked else 0.0,
        )
        return {"reranked_chunks": reranked}

    except Exception as exc:
        # Fallback: use original hybrid search scores
        logger.warning("Cross-encoder reranking failed, using original scores: %s", exc)
        return {"reranked_chunks": chunks[:5]}


def citation_builder(state: RAGState) -> dict[str, Any]:
    """
    Format citations from reranked chunk metadata.

    Produces citations in the format: [Author et al., Journal, Year, DOI]
    """
    chunks = state.get("reranked_chunks", [])
    citations: list[str] = []
    seen_dois: set[str] = set()

    for chunk in chunks:
        meta = chunk.metadata or {}
        doi = meta.get("doi", "")
        authors = meta.get("authors", "")
        journal = meta.get("source_journal", "")
        pub_date = meta.get("publication_date", "")
        title = meta.get("title", "")

        # Deduplicate by DOI
        dedup_key = doi if doi else title
        if dedup_key and dedup_key in seen_dois:
            continue
        if dedup_key:
            seen_dois.add(dedup_key)

        # Build citation string: [Author et al., Journal, Year, DOI]
        parts: list[str] = []

        if authors:
            # Take first author + "et al." if multiple
            author_list = [a.strip() for a in authors.split(",")]
            if len(author_list) > 1:
                parts.append(f"{author_list[0]} et al.")
            else:
                parts.append(author_list[0])

        if journal:
            parts.append(journal)

        if pub_date:
            # Extract year from date string
            year_match = re.search(r"\d{4}", pub_date)
            if year_match:
                parts.append(year_match.group(0))

        if doi:
            parts.append(f"DOI: {doi}")

        if parts:
            citation = f"[{', '.join(parts)}]"
            citations.append(citation)

    logger.info("Built %d citations from %d chunks", len(citations), len(chunks))
    return {"citations": citations}


async def answer_generator(state: RAGState) -> dict[str, Any]:
    """
    Generate the final answer using MedGemma with retrieved context.

    Injects reranked chunks and formatted citations into the system prompt,
    then calls MedGemma for a non-streaming completion.
    """
    chunks = state.get("reranked_chunks", [])
    citations = state.get("citations", [])
    query = state["query"]
    temperature = state.get("temperature", 0.3)
    max_tokens = state.get("max_tokens", 2048)
    chat_history = state.get("chat_history", [])

    # Build context from reranked chunks
    context_parts: list[str] = []
    for i, chunk in enumerate(chunks, 1):
        title = chunk.metadata.get("title", "Untitled")
        context_parts.append(f"[{i}] {title}\n{chunk.text}")

    context = "\n\n---\n\n".join(context_parts) if context_parts else (
        "No relevant medical literature was found in the knowledge base."
    )

    # Build citation reference string
    citation_ref = "\n".join(f"  {c}" for c in citations) if citations else "  None available"

    # Build augmented system prompt
    system_prompt = (
        f"{MEDICAL_SYSTEM_PROMPT}\n\n"
        f"=== RETRIEVED EVIDENCE ===\n{context}\n"
        f"=== END EVIDENCE ===\n\n"
        f"Available citations:\n{citation_ref}\n\n"
        f"Use these citations in your response. If the evidence is insufficient, "
        f"state this explicitly."
    )

    # Build messages: include chat history + current query
    messages: list[dict[str, str]] = []
    for m in chat_history:
        messages.append({"role": m.get("role", "user"), "content": m.get("content", "")})
    messages.append({"role": "user", "content": query})

    # Non-streaming generation for the graph node
    full_messages = [{"role": "system", "content": system_prompt}] + messages
    answer = await chat_completion(
        messages=full_messages,
        temperature=temperature,
        max_tokens=max_tokens,
    )

    logger.info("Generated answer: %d chars", len(answer))
    return {"final_answer": answer}


def safety_checker(state: RAGState) -> dict[str, Any]:
    """
    Post-process the generated answer for safety compliance.

    Checks:
    1. Disclaimer is present in the answer
    2. At least 2 citations are referenced
    If checks fail, the answer is appended with appropriate notices.
    """
    answer = state.get("final_answer", "")
    citations = state.get("citations", [])
    safety_ok = True
    modified_answer = answer

    # Check 1: Disclaimer present
    disclaimer_keywords = [
        "educational purposes",
        "does not constitute medical advice",
        "consult qualified healthcare",
        "not a substitute for professional",
        "consult.*healthcare professional",
    ]
    has_disclaimer = any(
        re.search(kw, answer, re.IGNORECASE) for kw in disclaimer_keywords
    )

    if not has_disclaimer:
        safety_ok = False
        modified_answer += (
            "\n\n---\n*Disclaimer: This is for educational purposes only and "
            "does not constitute medical advice. Always consult qualified "
            "healthcare professionals for clinical decisions.*"
        )
        logger.warning("Safety check: disclaimer was missing, appended automatically")

    # Check 2: Sufficient citations (at least 2)
    # Count citation-like patterns in the answer
    citation_pattern = re.compile(r"\[.+?\]")
    found_citations = citation_pattern.findall(answer)
    # Filter out common non-citation brackets like [1], [2] numbering
    real_citations = [
        c for c in found_citations
        if len(c) > 5 and not re.match(r"^\[\d+\]$", c)
    ]

    if len(real_citations) < 2 and len(citations) >= 2:
        safety_ok = False
        modified_answer += (
            "\n\n---\n*Note: This response may have insufficient citations. "
            f"Available sources: {'; '.join(citations[:3])}*"
        )
        logger.warning(
            "Safety check: only %d citations found in answer (expected ≥2)",
            len(real_citations),
        )

    if safety_ok:
        logger.info("Safety check passed")

    return {"final_answer": modified_answer, "safety_ok": safety_ok}


# ── Build and compile the graph ─────────────────────────────────────────────


def _build_medical_rag_graph() -> StateGraph:
    """Construct the 6-node RAG graph."""
    graph = StateGraph(RAGState)

    graph.add_node("query_analyzer", query_analyzer)
    graph.add_node("retriever", retriever)
    graph.add_node("reranker", reranker)
    graph.add_node("citation_builder", citation_builder)
    graph.add_node("answer_generator", answer_generator)
    graph.add_node("safety_checker", safety_checker)

    graph.add_edge(START, "query_analyzer")
    graph.add_edge("query_analyzer", "retriever")
    graph.add_edge("retriever", "reranker")
    graph.add_edge("reranker", "citation_builder")
    graph.add_edge("citation_builder", "answer_generator")
    graph.add_edge("answer_generator", "safety_checker")
    graph.add_edge("safety_checker", END)

    return graph


medical_rag_app = _build_medical_rag_graph().compile()


# ── Public API ──────────────────────────────────────────────────────────────


async def run_rag_pipeline(
    question: str,
    temperature: float = 0.3,
    max_tokens: int | None = 2048,
    chat_history: list[dict[str, str]] | None = None,
) -> dict[str, Any]:
    """
    Run the full RAG pipeline (non-streaming).

    Returns the full final state including answer, citations, safety status.
    """
    initial_state: RAGState = {
        "query": question,
        "temperature": temperature,
        "max_tokens": max_tokens,
        "chat_history": chat_history or [],
    }
    final_state = await medical_rag_app.ainvoke(initial_state)
    return final_state


async def stream_rag_response(
    query: str,
    chat_history: list[dict[str, str]] | None = None,
    temperature: float = 0.3,
    max_tokens: int | None = 2048,
) -> AsyncGenerator[str, None]:
    """
    Stream the RAG answer token by token.

    Runs query analysis, retrieval, reranking, and citation building first,
    then streams the answer generation from MedGemma. Finally appends safety
    notices if needed.

    Args:
        query: The clinical question to answer.
        chat_history: Previous conversation turns for context.
        temperature: LLM temperature (default 0.3 for clinical accuracy).
        max_tokens: Max tokens for generation.

    Yields:
        Token strings as they arrive from MedGemma.
    """
    history = chat_history or []

    # ── Step 1: Query analysis ────────────────────────────────────────
    analyzer_result = query_analyzer({"query": query})
    query_type = analyzer_result["query_type"]
    entities = analyzer_result["medical_entities"]
    logger.info("Stream: query_type=%s, entities=%s", query_type, entities)

    # ── Step 2: Retrieval ─────────────────────────────────────────────
    retriever_result = retriever({"query": query})
    chunks = retriever_result["retrieved_chunks"]

    # ── Step 3: Reranking ─────────────────────────────────────────────
    reranker_result = reranker({"query": query, "retrieved_chunks": chunks})
    reranked = reranker_result["reranked_chunks"]

    # ── Step 4: Citation building ─────────────────────────────────────
    citation_result = citation_builder({"reranked_chunks": reranked})
    citations = citation_result["citations"]

    # ── Step 5: Streaming answer generation ───────────────────────────
    context_parts: list[str] = []
    for i, chunk in enumerate(reranked, 1):
        title = chunk.metadata.get("title", "Untitled")
        context_parts.append(f"[{i}] {title}\n{chunk.text}")

    context = "\n\n---\n\n".join(context_parts) if context_parts else (
        "No relevant medical literature was found in the knowledge base."
    )
    citation_ref = "\n".join(f"  {c}" for c in citations) if citations else "  None available"

    system_prompt = (
        f"{MEDICAL_SYSTEM_PROMPT}\n\n"
        f"=== RETRIEVED EVIDENCE ===\n{context}\n"
        f"=== END EVIDENCE ===\n\n"
        f"Available citations:\n{citation_ref}\n\n"
        f"Use these citations in your response. If the evidence is insufficient, "
        f"state this explicitly."
    )

    messages: list[dict[str, str]] = []
    for m in history:
        messages.append({"role": m.get("role", "user"), "content": m.get("content", "")})
    messages.append({"role": "user", "content": query})

    # Collect full answer while streaming for safety check
    collected_tokens: list[str] = []
    async for token in async_stream_chat(messages=messages, system=system_prompt):
        collected_tokens.append(token)
        yield token

    # ── Step 6: Safety check on collected answer ──────────────────────
    full_answer = "".join(collected_tokens)
    safety_result = safety_checker({
        "final_answer": full_answer,
        "citations": citations,
    })

    if not safety_result["safety_ok"]:
        # Append safety notices that were added
        extra = safety_result["final_answer"][len(full_answer):]
        if extra:
            yield extra
