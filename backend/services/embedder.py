"""
Embedding service using sentence-transformers and ChromaDB.

Handles text chunking, embedding generation, and persistent storage
in ChromaDB for later semantic retrieval.
"""

from __future__ import annotations

import hashlib
import re
from typing import Any

import chromadb
from chromadb.utils.embedding_functions import SentenceTransformerEmbeddingFunction

from config import settings

_chroma_client: chromadb.PersistentClient | None = None
_embedding_fn: SentenceTransformerEmbeddingFunction | None = None


def get_chroma_client() -> chromadb.PersistentClient:
    global _chroma_client
    if _chroma_client is None:
        _chroma_client = chromadb.PersistentClient(
            path=settings.chroma_persist_dir,
        )
    return _chroma_client


def get_embedding_function() -> SentenceTransformerEmbeddingFunction:
    global _embedding_fn
    if _embedding_fn is None:
        _embedding_fn = SentenceTransformerEmbeddingFunction(
            model_name=settings.embedding_model,
        )
    return _embedding_fn


def get_collection() -> chromadb.Collection:
    client = get_chroma_client()
    return client.get_or_create_collection(
        name=settings.chroma_collection,
        embedding_function=get_embedding_function(),
        metadata={"hnsw:space": "cosine"},
    )


def chunk_text(
    text: str,
    chunk_size: int = 512,
    chunk_overlap: int = 64,
) -> list[str]:
    """
    Split text into overlapping chunks by character count,
    respecting sentence boundaries where possible.
    """
    if not text or not text.strip():
        return []

    sentences = re.split(r"(?<=[.!?])\s+", text.strip())
    chunks: list[str] = []
    current_chunk: list[str] = []
    current_length = 0

    for sentence in sentences:
        sentence_len = len(sentence)

        if current_length + sentence_len > chunk_size and current_chunk:
            chunks.append(" ".join(current_chunk))

            overlap_chunk: list[str] = []
            overlap_len = 0
            for s in reversed(current_chunk):
                if overlap_len + len(s) <= chunk_overlap:
                    overlap_chunk.insert(0, s)
                    overlap_len += len(s) + 1
                else:
                    break

            current_chunk = overlap_chunk
            current_length = overlap_len

        current_chunk.append(sentence)
        current_length += sentence_len + 1

    if current_chunk:
        chunks.append(" ".join(current_chunk))

    return chunks


def _make_doc_id(source_url: str, chunk_index: int) -> str:
    raw = f"{source_url}::chunk_{chunk_index}"
    return hashlib.sha256(raw.encode()).hexdigest()[:16]


def embed_and_store(
    text: str,
    metadata: dict[str, Any],
    chunk_size: int = 512,
    chunk_overlap: int = 64,
) -> int:
    """
    Chunk text, generate embeddings, and store in ChromaDB.
    Returns the number of chunks stored.
    """
    chunks = chunk_text(text, chunk_size, chunk_overlap)
    if not chunks:
        return 0

    collection = get_collection()
    source_url = metadata.get("source_url", "unknown")

    ids: list[str] = []
    documents: list[str] = []
    metadatas: list[dict[str, Any]] = []

    for i, chunk in enumerate(chunks):
        doc_id = _make_doc_id(source_url, i)
        ids.append(doc_id)
        documents.append(chunk)
        metadatas.append({
            **{k: str(v) for k, v in metadata.items()},
            "chunk_index": str(i),
            "total_chunks": str(len(chunks)),
        })

    collection.upsert(ids=ids, documents=documents, metadatas=metadatas)
    return len(chunks)


def get_collection_stats() -> dict[str, Any]:
    collection = get_collection()
    return {
        "collection_name": collection.name,
        "document_count": collection.count(),
    }
