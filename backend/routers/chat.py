"""
OpenAI-compatible /v1/chat/completions endpoint.

Accepts the standard OpenAI ChatCompletion request format, runs the RAG
pipeline via the LangGraph agent, and streams the response back as SSE
in OpenAI's chunk format.
"""

from __future__ import annotations

import time
import uuid
from typing import AsyncGenerator

from fastapi import APIRouter, HTTPException
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from agents.rag_graph import run_rag_pipeline, run_rag_pipeline_stream

router = APIRouter()


# ── Request / Response Models (OpenAI-compatible) ────────────────────


class ChatMessage(BaseModel):
    role: str
    content: str


class ChatCompletionRequest(BaseModel):
    model: str = Field(default="medgemma")
    messages: list[ChatMessage]
    temperature: float = Field(default=0.7, ge=0.0, le=2.0)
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


# ── Helpers ──────────────────────────────────────────────────────────


def _make_chunk_id() -> str:
    return f"chatcmpl-{uuid.uuid4().hex[:24]}"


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

    # Extract user question (last user message)
    user_question = ""
    for msg in reversed(request.messages):
        if msg.role == "user":
            user_question = msg.content
            break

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
    async for token in run_rag_pipeline_stream(
        question=user_question,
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

    # Final chunk: finish_reason
    final_chunk = StreamChunk(
        id=chunk_id,
        created=created,
        model=model,
        choices=[StreamChoice(delta=ChoiceDelta(), finish_reason="stop")],
    )
    yield f"data: {final_chunk.model_dump_json()}\n\n"
    yield "data: [DONE]\n\n"


# ── Endpoint ─────────────────────────────────────────────────────────


@router.post("/v1/chat/completions")
async def chat_completions(request: ChatCompletionRequest):
    """OpenAI-compatible chat completions endpoint (streaming + non-streaming)."""
    user_question = ""
    for msg in reversed(request.messages):
        if msg.role == "user":
            user_question = msg.content
            break

    if not user_question:
        raise HTTPException(status_code=400, detail="No user message provided.")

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

    try:
        answer = await run_rag_pipeline(
            question=user_question,
            temperature=request.temperature,
            max_tokens=request.max_tokens,
        )
    except Exception as e:
        raise HTTPException(status_code=500, detail=f"RAG pipeline error: {str(e)}")

    return ChatCompletionResponse(
        id=_make_chunk_id(),
        created=int(time.time()),
        model=request.model,
        choices=[NonStreamChoice(message=ChoiceMessage(content=answer))],
        usage=Usage(),
    )
