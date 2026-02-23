"""
Semantic search service.

Queries ChromaDB with the user's question and returns the most
relevant passages for RAG context augmentation.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from services.embedder import get_collection


@dataclass
class RetrievedPassage:
    content: str
    metadata: dict[str, Any]
    distance: float


def retrieve(
    query: str,
    top_k: int = 5,
    where: dict[str, Any] | None = None,
) -> list[RetrievedPassage]:
    """
    Perform semantic search against the ChromaDB collection.

    Args:
        query: The user's question or search query.
        top_k: Number of results to return.
        where: Optional ChromaDB metadata filter.
    """
    collection = get_collection()

    if collection.count() == 0:
        return []

    query_params: dict[str, Any] = {
        "query_texts": [query],
        "n_results": min(top_k, collection.count()),
    }

    if where:
        query_params["where"] = where

    results = collection.query(**query_params)

    passages: list[RetrievedPassage] = []
    documents = results.get("documents", [[]])[0]
    metadatas = results.get("metadatas", [[]])[0]
    distances = results.get("distances", [[]])[0]

    for doc, meta, dist in zip(documents, metadatas, distances):
        passages.append(
            RetrievedPassage(content=doc, metadata=meta or {}, distance=dist)
        )

    return passages


def format_context(passages: list[RetrievedPassage]) -> str:
    """Format retrieved passages into a context string for the LLM prompt."""
    if not passages:
        return "No relevant medical literature was found in the knowledge base."

    parts: list[str] = []
    for i, passage in enumerate(passages, 1):
        source = passage.metadata.get("source_url", "unknown source")
        title = passage.metadata.get("title", "")
        header = f"[{i}] {title}" if title else f"[{i}]"
        parts.append(f"{header} (source: {source})\n{passage.content}")

    return "\n\n---\n\n".join(parts)
