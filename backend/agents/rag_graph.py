"""
LangGraph RAG agent.

Implements a Retrieve-Augment-Generate pipeline as a LangGraph StateGraph:
    [START] --> retrieve --> augment_prompt --> generate --> [END]
"""

from __future__ import annotations

from typing import Any, AsyncGenerator, TypedDict

from langgraph.graph import END, START, StateGraph

from services.medgemma import (
    MEDICAL_SYSTEM_PROMPT,
    chat_completion,
    chat_completion_stream,
)
from services.retriever import RetrievedPassage, format_context, retrieve


class RAGState(TypedDict, total=False):
    question: str
    passages: list[RetrievedPassage]
    context: str
    messages: list[dict[str, str]]
    answer: str
    temperature: float
    max_tokens: int | None


def retrieve_node(state: RAGState) -> dict[str, Any]:
    question = state["question"]
    passages = retrieve(query=question, top_k=5)
    return {"passages": passages}


def augment_prompt_node(state: RAGState) -> dict[str, Any]:
    question = state["question"]
    passages = state.get("passages", [])
    context = format_context(passages)

    user_message = (
        f"Based on the following medical literature excerpts, "
        f"answer the question below.\n\n"
        f"=== RETRIEVED CONTEXT ===\n{context}\n"
        f"=== END CONTEXT ===\n\n"
        f"Question: {question}"
    )

    messages = [
        {"role": "system", "content": MEDICAL_SYSTEM_PROMPT},
        {"role": "user", "content": user_message},
    ]

    return {"context": context, "messages": messages}


async def generate_node(state: RAGState) -> dict[str, Any]:
    messages = state["messages"]
    temperature = state.get("temperature", 0.7)
    max_tokens = state.get("max_tokens", 2048)

    answer = await chat_completion(
        messages=messages,
        temperature=temperature,
        max_tokens=max_tokens,
    )
    return {"answer": answer}


def build_rag_graph() -> StateGraph:
    graph = StateGraph(RAGState)

    graph.add_node("retrieve", retrieve_node)
    graph.add_node("augment_prompt", augment_prompt_node)
    graph.add_node("generate", generate_node)

    graph.add_edge(START, "retrieve")
    graph.add_edge("retrieve", "augment_prompt")
    graph.add_edge("augment_prompt", "generate")
    graph.add_edge("generate", END)

    return graph.compile()


rag_graph = build_rag_graph()


async def run_rag_pipeline(
    question: str,
    temperature: float = 0.7,
    max_tokens: int | None = 2048,
) -> str:
    """Run the full RAG pipeline (non-streaming). Returns the answer string."""
    initial_state: RAGState = {
        "question": question,
        "temperature": temperature,
        "max_tokens": max_tokens,
    }
    final_state = await rag_graph.ainvoke(initial_state)
    return final_state.get("answer", "")


async def run_rag_pipeline_stream(
    question: str,
    temperature: float = 0.7,
    max_tokens: int | None = 2048,
) -> AsyncGenerator[str, None]:
    """
    Run the RAG pipeline with streaming generation.
    Retrieval and prompt augmentation run first, then generation streams tokens.
    """
    passages = retrieve(query=question, top_k=5)
    context = format_context(passages)

    user_message = (
        f"Based on the following medical literature excerpts, "
        f"answer the question below.\n\n"
        f"=== RETRIEVED CONTEXT ===\n{context}\n"
        f"=== END CONTEXT ===\n\n"
        f"Question: {question}"
    )

    messages = [
        {"role": "system", "content": MEDICAL_SYSTEM_PROMPT},
        {"role": "user", "content": user_message},
    ]

    async for token in chat_completion_stream(
        messages=messages,
        temperature=temperature,
        max_tokens=max_tokens,
    ):
        yield token
