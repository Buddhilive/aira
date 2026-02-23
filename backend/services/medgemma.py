"""
MedGemma vLLM client wrapper.

Wraps the OpenAI Python client to communicate with the vLLM server
serving MedGemma at the configured endpoint.
"""

from __future__ import annotations

from typing import AsyncGenerator

from openai import AsyncOpenAI

from config import settings

_client: AsyncOpenAI | None = None


def get_client() -> AsyncOpenAI:
    global _client
    if _client is None:
        _client = AsyncOpenAI(
            base_url=settings.medgemma_base_url,
            api_key="EMPTY",  # vLLM does not require a real API key
        )
    return _client


MEDICAL_SYSTEM_PROMPT = (
    "You are AIRA, an AI-powered Research Assistant specialized in medical "
    "literature and clinical knowledge. You provide evidence-based answers "
    "grounded in peer-reviewed research.\n\n"
    "Guidelines:\n"
    "- Always cite the source passages provided in the context.\n"
    "- If the context does not contain enough information to answer, say so "
    "clearly rather than speculating.\n"
    "- Use precise medical terminology but explain complex concepts when needed.\n"
    "- Highlight any limitations or conflicting evidence in the literature.\n"
    "- Never provide specific clinical diagnoses or treatment recommendations "
    "for individual patients."
)


async def chat_completion(
    messages: list[dict[str, str]],
    temperature: float = 0.7,
    max_tokens: int | None = 2048,
) -> str:
    """Non-streaming chat completion via vLLM."""
    client = get_client()
    response = await client.chat.completions.create(
        model=settings.medgemma_model,
        messages=messages,
        temperature=temperature,
        max_tokens=max_tokens,
        stream=False,
    )
    return response.choices[0].message.content or ""


async def chat_completion_stream(
    messages: list[dict[str, str]],
    temperature: float = 0.7,
    max_tokens: int | None = 2048,
) -> AsyncGenerator[str, None]:
    """Streaming chat completion via vLLM. Yields token strings."""
    client = get_client()
    stream = await client.chat.completions.create(
        model=settings.medgemma_model,
        messages=messages,
        temperature=temperature,
        max_tokens=max_tokens,
        stream=True,
    )
    async for chunk in stream:
        if chunk.choices and chunk.choices[0].delta.content:
            yield chunk.choices[0].delta.content
