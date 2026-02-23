"""
MedGemma vLLM client wrapper.

OpenAI-compatible client for the vLLM server serving MedGemma.
Provides both streaming and non-streaming chat completion methods
with automatic retry on connection failures.
"""

from __future__ import annotations

import asyncio
import logging
from typing import AsyncGenerator

from openai import AsyncOpenAI, APIConnectionError, APITimeoutError

from config import settings

logger = logging.getLogger(__name__)

# ── Singleton client ────────────────────────────────────────────────────────

_client: AsyncOpenAI | None = None


def get_client() -> AsyncOpenAI:
    """Get or create the singleton AsyncOpenAI client for vLLM."""
    global _client
    if _client is None:
        logger.info(
            "Initializing MedGemma client (base_url=%s, model=%s)",
            settings.medgemma_base_url,
            settings.medgemma_model,
        )
        _client = AsyncOpenAI(
            base_url=settings.medgemma_base_url,
            api_key=settings.medgemma_api_key,
        )
    return _client


# ── Medical system prompt ───────────────────────────────────────────────────

MEDICAL_SYSTEM_PROMPT = (
    "You are MedEvidence, an AI clinical decision support assistant. "
    "You provide evidence-based answers grounded exclusively in peer-reviewed "
    "open access medical literature. For every claim you make, you MUST cite "
    "the source article with: [Author et al., Journal, Year, DOI]. "
    "Always include a disclaimer: 'This is for educational purposes only and "
    "does not constitute medical advice. Always consult qualified healthcare "
    "professionals for clinical decisions.' "
    "If retrieved evidence is insufficient, explicitly state this rather than "
    "speculating."
)

# ── Retry configuration ────────────────────────────────────────────────────

MAX_RETRIES = 3
RETRY_BASE_DELAY = 1.0  # seconds, doubles on each retry


# ── Chat completion functions ───────────────────────────────────────────────


async def chat_completion(
    messages: list[dict[str, str]],
    temperature: float = 0.3,
    max_tokens: int | None = 2048,
) -> str:
    """Non-streaming chat completion via vLLM with retry."""
    client = get_client()

    for attempt in range(1, MAX_RETRIES + 1):
        try:
            response = await client.chat.completions.create(
                model=settings.medgemma_model,
                messages=messages,
                temperature=temperature,
                max_tokens=max_tokens,
                stream=False,
            )
            return response.choices[0].message.content or ""

        except (APIConnectionError, APITimeoutError) as exc:
            if attempt == MAX_RETRIES:
                logger.error(
                    "MedGemma chat_completion failed after %d retries: %s",
                    MAX_RETRIES,
                    exc,
                )
                raise
            delay = RETRY_BASE_DELAY * (2 ** (attempt - 1))
            logger.warning(
                "MedGemma connection error (attempt %d/%d), retrying in %.1fs: %s",
                attempt,
                MAX_RETRIES,
                delay,
                exc,
            )
            await asyncio.sleep(delay)

    return ""  # unreachable, satisfies type checker


async def chat_completion_stream(
    messages: list[dict[str, str]],
    temperature: float = 0.3,
    max_tokens: int | None = 2048,
) -> AsyncGenerator[str, None]:
    """Streaming chat completion via vLLM. Yields token strings with retry."""
    client = get_client()

    for attempt in range(1, MAX_RETRIES + 1):
        try:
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
            return  # successful stream complete

        except (APIConnectionError, APITimeoutError) as exc:
            if attempt == MAX_RETRIES:
                logger.error(
                    "MedGemma stream failed after %d retries: %s",
                    MAX_RETRIES,
                    exc,
                )
                raise
            delay = RETRY_BASE_DELAY * (2 ** (attempt - 1))
            logger.warning(
                "MedGemma stream connection error (attempt %d/%d), retrying in %.1fs: %s",
                attempt,
                MAX_RETRIES,
                delay,
                exc,
            )
            await asyncio.sleep(delay)


async def async_stream_chat(
    messages: list[dict[str, str]],
    system: str = MEDICAL_SYSTEM_PROMPT,
) -> AsyncGenerator[str, None]:
    """
    Stream SSE chunks from vLLM with a prepended system prompt.

    This is the primary interface used by the RAG agent's answer_generator.
    It prepends the system message, then delegates to chat_completion_stream
    which handles retry logic.

    Args:
        messages: Conversation messages (user/assistant turns).
        system: System prompt to prepend. Defaults to MEDICAL_SYSTEM_PROMPT.

    Yields:
        Token strings as they arrive from the vLLM endpoint.
    """
    full_messages = [{"role": "system", "content": system}] + messages
    logger.debug(
        "async_stream_chat: %d messages (including system), model=%s",
        len(full_messages),
        settings.medgemma_model,
    )

    async for token in chat_completion_stream(full_messages):
        yield token
