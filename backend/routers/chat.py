"""
OpenAI-compatible /v1/chat/completions and /v1/models endpoints.

Accepts the standard OpenAI ChatCompletion request format, runs the
LangGraph RAG agent, and returns responses in OpenAI-compatible format.
Supports both streaming (SSE) and non-streaming modes.
"""

from __future__ import annotations

import logging
import time
import uuid
from typing import AsyncGenerator

from fastapi import APIRouter, HTTPException
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from agents.rag_graph import run_rag_pipeline, stream_rag_response

router = APIRouter()
logger = logging.getLogger(__name__)


# ── Request / Response Models (OpenAI-compatible) ────────────────────────────


class ChatMessage(BaseModel):
    role: str
    content: str


class ChatCompletionRequest(BaseModel):
    model: str = Field(default="medgemma-27b")
    messages: list[ChatMessage]
    temperature: float = Field(default=0.3, ge=0.0, le=2.0)
    max_tokens: int | None = Field(default=2048, ge=1)
    stream: bool = False
    top_p: float = Field(default=1.0, ge=0.0, le=1.0)


class ChoiceDelta(BaseModel):
    role: str | None = None
    content: str | None = None


class StreamChoice(BaseModel):
    index: int = 0
    delta: ChoiceDelta
    finish_reason: str | None = None


class StreamChunk(BaseModel):
    id: str
    object: str = "chat.completion.chunk"
    created: int
    model: str
    choices: list[StreamChoice]


class ChoiceMessage(BaseModel):
    role: str = "assistant"
    content: str


class NonStreamChoice(BaseModel):
    index: int = 0
    message: ChoiceMessage
    finish_reason: str = "stop"


class Usage(BaseModel):
    prompt_tokens: int = 0
    completion_tokens: int = 0
    total_tokens: int = 0


class ChatCompletionResponse(BaseModel):
    id: str
    object: str = "chat.completion"
    created: int
    model: str
    choices: list[NonStreamChoice]
    usage: Usage


class ModelInfo(BaseModel):
    id: str
    object: str = "model"
    created: int = 0
    owned_by: str = "aira"


class ModelListResponse(BaseModel):
    object: str = "list"
    data: list[ModelInfo]


# ── Helpers ──────────────────────────────────────────────────────────────────


def _make_chunk_id() -> str:
    return f"chatcmpl-{uuid.uuid4().hex[:24]}"


def _extract_user_question(messages: list[ChatMessage]) -> str:
    """Extract the last user message as the clinical query."""
    for msg in reversed(messages):
        if msg.role == "user":
            return msg.content
    return ""


def _build_chat_history(messages: list[ChatMessage]) -> list[dict[str, str]]:
    """Build chat history from all messages except the last user message."""
    history: list[dict[str, str]] = []
    # Include all messages except the very last user message (that's the query)
    found_last_user = False
    for msg in reversed(messages):
        if msg.role == "user" and not found_last_user:
            found_last_user = True
            continue
        history.append({"role": msg.role, "content": msg.content})
    history.reverse()
    return history


def _extract_dois(citations: list[str]) -> list[str]:
    """Extract DOI values from citation strings."""
    import re

    dois: list[str] = []
    for citation in citations:
        match = re.search(r"DOI:\s*(\S+?)[\]\s,]", citation)
        if match:
            dois.append(match.group(1).rstrip("]"))
    return dois


async def _stream_rag_response(
    request: ChatCompletionRequest,
) -> AsyncGenerator[str, None]:
    """Async generator that yields OpenAI-compatible SSE chunks."""
    chunk_id = _make_chunk_id()
    created = int(time.time())
    model = request.model

    # First chunk: role announcement
    first_chunk = StreamChunk(
        id=chunk_id,
        created=created,
        model=model,
        choices=[StreamChoice(delta=ChoiceDelta(role="assistant", content=""))],
    )
    yield f"data: {first_chunk.model_dump_json()}\n\n"

    # Extract user question and chat history
    user_question = _extract_user_question(request.messages)
    chat_history = _build_chat_history(request.messages)

    if not user_question:
        error_chunk = StreamChunk(
            id=chunk_id,
            created=created,
            model=model,
            choices=[
                StreamChoice(
                    delta=ChoiceDelta(content="Error: No user message found."),
                    finish_reason="stop",
                )
            ],
        )
        yield f"data: {error_chunk.model_dump_json()}\n\n"
        yield "data: [DONE]\n\n"
        return

    # Stream tokens from the RAG pipeline
    try:
        async for token in stream_rag_response(
            query=user_question,
            chat_history=chat_history,
            temperature=request.temperature,
            max_tokens=request.max_tokens,
        ):
            chunk = StreamChunk(
                id=chunk_id,
                created=created,
                model=model,
                choices=[StreamChoice(delta=ChoiceDelta(content=token))],
            )
            yield f"data: {chunk.model_dump_json()}\n\n"
    except Exception as exc:
        logger.error("Streaming RAG pipeline error: %s", exc)
        error_chunk = StreamChunk(
            id=chunk_id,
            created=created,
            model=model,
            choices=[
                StreamChoice(
                    delta=ChoiceDelta(content=f"\n\n[Error: {str(exc)}]"),
                    finish_reason="stop",
                )
            ],
        )
        yield f"data: {error_chunk.model_dump_json()}\n\n"

    # Final chunk: finish_reason
    final_chunk = StreamChunk(
        id=chunk_id,
        created=created,
        model=model,
        choices=[StreamChoice(delta=ChoiceDelta(), finish_reason="stop")],
    )
    yield f"data: {final_chunk.model_dump_json()}\n\n"
    yield "data: [DONE]\n\n"


# ── Endpoints ────────────────────────────────────────────────────────────────


@router.post("/v1/chat/completions")
async def chat_completions(request: ChatCompletionRequest):
    """
    OpenAI-compatible chat completions endpoint.

    Accepts the standard ChatCompletion request format, runs the LangGraph
    RAG agent, and returns either a streaming SSE response or a full JSON
    response depending on the `stream` parameter.
    """
    user_question = _extract_user_question(request.messages)

    if not user_question:
        raise HTTPException(status_code=400, detail="No user message provided.")

    logger.info(
        "Chat completion request: model=%s, stream=%s, query='%s'",
        request.model,
        request.stream,
        user_question[:80],
    )

    if request.stream:
        return StreamingResponse(
            _stream_rag_response(request),
            media_type="text/event-stream",
            headers={
                "Cache-Control": "no-cache",
                "Connection": "keep-alive",
                "X-Accel-Buffering": "no",
            },
        )

    # Non-streaming: run full RAG pipeline
    try:
        chat_history = _build_chat_history(request.messages)
        result = await run_rag_pipeline(
            question=user_question,
            temperature=request.temperature,
            max_tokens=request.max_tokens,
            chat_history=chat_history,
        )

        answer = result.get("final_answer", "")
        citations = result.get("citations", [])
        dois = _extract_dois(citations)

        response = ChatCompletionResponse(
            id=_make_chunk_id(),
            created=int(time.time()),
            model=request.model,
            choices=[NonStreamChoice(message=ChoiceMessage(content=answer))],
            usage=Usage(),
        )

        # Include evidence sources as a custom header
        headers = {}
        if dois:
            headers["X-Evidence-Sources"] = ", ".join(dois)

        from fastapi.responses import JSONResponse

        return JSONResponse(
            content=response.model_dump(),
            headers=headers,
        )

    except Exception as exc:
        logger.error("RAG pipeline error: %s", exc, exc_info=True)
        raise HTTPException(status_code=500, detail=f"RAG pipeline error: {str(exc)}")


@router.get("/v1/models")
async def list_models():
    """
    List available models (OpenAI SDK compatibility).

    Returns the MedGemma model entry so OpenAI client libraries
    can discover and select it.
    """
    return ModelListResponse(
        data=[
            ModelInfo(
                id="medgemma-27b",
                created=int(time.time()),
                owned_by="aira",
            ),
        ]
    )
