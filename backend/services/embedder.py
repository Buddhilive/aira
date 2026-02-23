"""
Embedding and retrieval service using sentence-transformers and ChromaDB.

Handles document chunking, SPECTER2 embedding generation, persistent
storage in ChromaDB, and semantic / hybrid search for RAG retrieval.

Usage:
    from services.embedder import embed_and_store, semantic_search, hybrid_search
    from services.crawler import CrawledDocument

    count = embed_and_store(documents)
    results = semantic_search("myocardial infarction treatment", n_results=10)
    results = hybrid_search("diabetes screening guidelines")
"""

from __future__ import annotations

import hashlib
import logging
import math
import re
from collections import defaultdict
from typing import Any

import chromadb
from chromadb.utils.embedding_functions import SentenceTransformerEmbeddingFunction
from pydantic import BaseModel, Field
from rank_bm25 import BM25Okapi

from config import settings

logger = logging.getLogger(__name__)

# ── Pydantic Models ─────────────────────────────────────────────────────────


class RetrievedChunk(BaseModel):
    """A single retrieved text chunk with relevance score and source info."""

    text: str
    score: float
    metadata: dict[str, Any] = Field(default_factory=dict)
    citation: str = ""


# ── Singleton caches ────────────────────────────────────────────────────────

_chroma_client: chromadb.PersistentClient | None = None
_embedding_fn: SentenceTransformerEmbeddingFunction | None = None


def get_chroma_client() -> chromadb.PersistentClient:
    """Get or create a thread-safe ChromaDB persistent client."""
    global _chroma_client
    if _chroma_client is None:
        logger.info(
            "Initializing ChromaDB client (path=%s)", settings.chroma_persist_dir
        )
        _chroma_client = chromadb.PersistentClient(
            path=settings.chroma_persist_dir,
        )
    return _chroma_client


def get_embedding_function() -> SentenceTransformerEmbeddingFunction:
    """Get or create the SPECTER2 embedding function."""
    global _embedding_fn
    if _embedding_fn is None:
        logger.info("Loading embedding model: %s", settings.embedding_model)
        _embedding_fn = SentenceTransformerEmbeddingFunction(
            model_name=settings.embedding_model,
        )
        logger.info("Embedding model loaded successfully")
    return _embedding_fn


def get_collection() -> chromadb.Collection:
    """Get or create the 'medical_journals' ChromaDB collection."""
    client = get_chroma_client()
    return client.get_or_create_collection(
        name=settings.chroma_collection,
        embedding_function=get_embedding_function(),
        metadata={"hnsw:space": "cosine"},
    )


# ── Text Chunking ──────────────────────────────────────────────────────────


def _estimate_tokens(text: str) -> int:
    """Rough token count estimate (≈ 4 chars per token for English)."""
    return max(1, len(text) // 4)


def chunk_text(
    text: str,
    max_tokens: int = 512,
    overlap_sentences: int = 2,
) -> list[str]:
    """
    Split text into chunks by sentence boundaries, respecting max token limit.

    Uses sentence-level splitting to produce coherent, self-contained chunks
    suitable for embedding with SPECTER2 (768-dim, max 512 tokens).

    Args:
        text: Full text to chunk.
        max_tokens: Maximum tokens per chunk (~4 chars/token).
        overlap_sentences: Number of sentences to overlap between chunks.
    """
    if not text or not text.strip():
        return []

    # Split on sentence boundaries
    sentences = re.split(r"(?<=[.!?])\s+", text.strip())
    sentences = [s.strip() for s in sentences if s.strip()]

    if not sentences:
        return []

    max_chars = max_tokens * 4  # Rough char-to-token conversion
    chunks: list[str] = []
    current_sentences: list[str] = []
    current_length = 0

    for sentence in sentences:
        sentence_len = len(sentence)

        # If adding this sentence exceeds the limit, flush current chunk
        if current_length + sentence_len > max_chars and current_sentences:
            chunks.append(" ".join(current_sentences))

            # Keep overlap_sentences for continuity
            if overlap_sentences > 0 and len(current_sentences) > overlap_sentences:
                current_sentences = current_sentences[-overlap_sentences:]
                current_length = sum(len(s) + 1 for s in current_sentences)
            else:
                current_sentences = []
                current_length = 0

        current_sentences.append(sentence)
        current_length += sentence_len + 1

    # Flush remaining
    if current_sentences:
        chunks.append(" ".join(current_sentences))

    return chunks


# ── Document ID generation ─────────────────────────────────────────────────


def _make_chunk_id(source_url: str, doi: str, chunk_index: int) -> str:
    """Generate a deterministic ID for deduplication on re-crawl."""
    key = doi if doi else source_url
    raw = f"{key}::chunk_{chunk_index}"
    return hashlib.sha256(raw.encode()).hexdigest()[:20]


# ── Embed & Store ──────────────────────────────────────────────────────────


def embed_and_store(
    documents: list,
    batch_size: int = 100,
    max_tokens_per_chunk: int = 512,
) -> int:
    """
    Chunk documents, generate SPECTER2 embeddings, and upsert to ChromaDB.

    Args:
        documents: List of CrawledDocument objects.
        batch_size: Number of chunks per ChromaDB upsert batch.
        max_tokens_per_chunk: Max tokens per text chunk.

    Returns:
        Total number of chunks stored.
    """
    if not documents:
        logger.info("No documents to embed")
        return 0

    collection = get_collection()
    total_chunks_stored = 0

    # Accumulate all chunks for batched upsert
    all_ids: list[str] = []
    all_documents: list[str] = []
    all_metadatas: list[dict[str, Any]] = []

    for doc_idx, doc in enumerate(documents):
        text = doc.full_text if hasattr(doc, "full_text") else ""
        if not text:
            continue

        chunks = chunk_text(text, max_tokens=max_tokens_per_chunk)
        if not chunks:
            continue

        source_url = doc.url if hasattr(doc, "url") else ""
        doi = doc.doi if hasattr(doc, "doi") else ""

        for chunk_idx, chunk in enumerate(chunks):
            chunk_id = _make_chunk_id(source_url, doi, chunk_idx)

            metadata: dict[str, str] = {
                "source_journal": str(getattr(doc, "journal_name", "")),
                "source_key": str(getattr(doc, "source_key", "")),
                "doi": str(doi),
                "title": str(getattr(doc, "title", "")),
                "authors": ", ".join(getattr(doc, "authors", [])),
                "url": str(source_url),
                "publication_date": str(getattr(doc, "publication_date", "")),
                "chunk_index": str(chunk_idx),
                "total_chunks": str(len(chunks)),
            }

            all_ids.append(chunk_id)
            all_documents.append(chunk)
            all_metadatas.append(metadata)

        if (doc_idx + 1) % 50 == 0:
            logger.info(
                "Chunking progress: %d/%d documents processed",
                doc_idx + 1,
                len(documents),
            )

    if not all_ids:
        logger.warning("No chunks produced from %d documents", len(documents))
        return 0

    # Batch upsert to ChromaDB
    total_batches = math.ceil(len(all_ids) / batch_size)
    logger.info(
        "Upserting %d chunks in %d batches (batch_size=%d)",
        len(all_ids),
        total_batches,
        batch_size,
    )

    for batch_idx in range(0, len(all_ids), batch_size):
        batch_end = min(batch_idx + batch_size, len(all_ids))
        try:
            collection.upsert(
                ids=all_ids[batch_idx:batch_end],
                documents=all_documents[batch_idx:batch_end],
                metadatas=all_metadatas[batch_idx:batch_end],
            )
            total_chunks_stored += batch_end - batch_idx
        except Exception as exc:
            logger.error(
                "Failed to upsert batch %d–%d: %s",
                batch_idx,
                batch_end,
                exc,
            )

    logger.info(
        "Embedding complete: %d chunks stored from %d documents",
        total_chunks_stored,
        len(documents),
    )
    return total_chunks_stored


# ── Semantic Search ────────────────────────────────────────────────────────


def semantic_search(
    query: str,
    n_results: int = 10,
    filter_journal: str | None = None,
) -> list[RetrievedChunk]:
    """
    Perform semantic search against the ChromaDB collection.

    Args:
        query: Natural-language search query.
        n_results: Max results to return.
        filter_journal: Optional source_key to filter by journal.

    Returns:
        Ranked list of RetrievedChunk with cosine similarity scores.
    """
    collection = get_collection()

    if collection.count() == 0:
        logger.info("Collection is empty — no results")
        return []

    query_params: dict[str, Any] = {
        "query_texts": [query],
        "n_results": min(n_results, collection.count()),
    }

    if filter_journal:
        query_params["where"] = {"source_key": filter_journal}

    try:
        results = collection.query(**query_params)
    except Exception as exc:
        logger.error("Semantic search failed: %s", exc)
        return []

    chunks: list[RetrievedChunk] = []
    documents = results.get("documents", [[]])[0]
    metadatas = results.get("metadatas", [[]])[0]
    distances = results.get("distances", [[]])[0]

    for doc_text, meta, dist in zip(documents, metadatas, distances):
        # ChromaDB cosine distance → similarity score (1 - distance)
        similarity = max(0.0, 1.0 - dist)
        meta = meta or {}

        # Build citation string
        title = meta.get("title", "")
        authors = meta.get("authors", "")
        journal = meta.get("source_journal", "")
        doi = meta.get("doi", "")
        url = meta.get("url", "")

        citation_parts = []
        if authors:
            citation_parts.append(authors)
        if title:
            citation_parts.append(f'"{title}"')
        if journal:
            citation_parts.append(journal)
        if doi:
            citation_parts.append(f"DOI: {doi}")
        if url:
            citation_parts.append(url)

        citation = ". ".join(citation_parts) + "." if citation_parts else ""

        chunks.append(
            RetrievedChunk(
                text=doc_text,
                score=round(similarity, 4),
                metadata=meta,
                citation=citation,
            )
        )

    return chunks


# ── Hybrid Search (Semantic + BM25) ────────────────────────────────────────


def hybrid_search(
    query: str,
    n_results: int = 10,
    semantic_weight: float = 0.7,
    bm25_weight: float = 0.3,
) -> list[RetrievedChunk]:
    """
    Combine semantic and BM25 keyword search with score re-ranking.

    Fetches more candidates from semantic search, re-ranks using combined
    score = (semantic_weight * semantic_score) + (bm25_weight * bm25_score).

    Args:
        query: Natural-language search query.
        n_results: Final number of results to return.
        semantic_weight: Weight for semantic similarity score.
        bm25_weight: Weight for BM25 keyword relevance score.
    """
    # Fetch extra candidates for re-ranking
    candidate_count = min(n_results * 3, 50)
    semantic_results = semantic_search(query, n_results=candidate_count)

    if not semantic_results:
        return []

    # Build BM25 index from the retrieved documents
    tokenized_corpus = [
        chunk.text.lower().split() for chunk in semantic_results
    ]
    query_tokens = query.lower().split()

    try:
        bm25 = BM25Okapi(tokenized_corpus)
        bm25_scores = bm25.get_scores(query_tokens)
    except Exception as exc:
        logger.warning("BM25 scoring failed, falling back to semantic only: %s", exc)
        return semantic_results[:n_results]

    # Normalize BM25 scores to [0, 1]
    max_bm25 = max(bm25_scores) if max(bm25_scores) > 0 else 1.0
    normalized_bm25 = [s / max_bm25 for s in bm25_scores]

    # Combine scores and re-rank
    scored_results: list[tuple[float, RetrievedChunk]] = []
    for idx, chunk in enumerate(semantic_results):
        combined = (semantic_weight * chunk.score) + (
            bm25_weight * normalized_bm25[idx]
        )
        scored_results.append((combined, chunk))

    scored_results.sort(key=lambda x: x[0], reverse=True)

    # Update scores to combined values and return top N
    final: list[RetrievedChunk] = []
    for combined_score, chunk in scored_results[:n_results]:
        final.append(
            RetrievedChunk(
                text=chunk.text,
                score=round(combined_score, 4),
                metadata=chunk.metadata,
                citation=chunk.citation,
            )
        )

    return final


# ── Collection Stats ───────────────────────────────────────────────────────


def get_collection_stats() -> dict[str, Any]:
    """
    Return ChromaDB collection statistics including per-journal counts.
    """
    collection = get_collection()
    total_count = collection.count()

    stats: dict[str, Any] = {
        "collection_name": collection.name,
        "total_chunks": total_count,
        "per_journal": {},
    }

    if total_count == 0:
        return stats

    # Get per-journal counts by querying distinct source_keys
    try:
        # Fetch a sample of metadata to discover journal keys
        sample = collection.get(
            limit=min(total_count, 1000),
            include=["metadatas"],
        )
        journal_counts: dict[str, int] = defaultdict(int)
        for meta in sample.get("metadatas", []):
            if meta:
                key = meta.get("source_key", "unknown")
                journal_counts[key] += 1

        # If we sampled everything, counts are exact; otherwise approximate
        if total_count <= 1000:
            stats["per_journal"] = dict(journal_counts)
            stats["counts_exact"] = True
        else:
            # Scale up proportionally for an estimate
            scale = total_count / 1000
            stats["per_journal"] = {
                k: int(v * scale) for k, v in journal_counts.items()
            }
            stats["counts_exact"] = False

    except Exception as exc:
        logger.warning("Failed to compute per-journal stats: %s", exc)
        stats["per_journal"] = {}

    return stats
