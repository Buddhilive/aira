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

import httpx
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


# ── Health & readiness checks ───────────────────────────────────────────────


async def check_vllm_health() -> bool:
    """
    Check if the vLLM server is healthy via GET /health.

    Returns:
        True if the health endpoint returns HTTP 200, False otherwise.
    """
    # Derive the base server URL from the OpenAI-compatible base URL
    # e.g. http://vllm:8888/v1 -> http://vllm:8888
    base = settings.medgemma_base_url.rstrip("/")
    if base.endswith("/v1"):
        base = base[:-3]

    try:
        async with httpx.AsyncClient(timeout=5.0) as client:
            resp = await client.get(f"{base}/health")
            healthy = resp.status_code == 200
            logger.debug("vLLM health check: status=%d healthy=%s", resp.status_code, healthy)
            return healthy
    except httpx.HTTPError as exc:
        logger.debug("vLLM health check failed: %s", exc)
        return False


async def get_model_info() -> dict:
    """
    Get information about loaded models via GET /v1/models.

    Returns:
        Parsed JSON response from the vLLM /v1/models endpoint.
    """
    try:
        async with httpx.AsyncClient(timeout=10.0) as client:
            resp = await client.get(
                f"{settings.medgemma_base_url.rstrip('/')}/models",
                headers={"Authorization": f"Bearer {settings.medgemma_api_key}"},
            )
            resp.raise_for_status()
            data = resp.json()
            logger.info(
                "vLLM models loaded: %s",
                [m.get("id") for m in data.get("data", [])],
            )
            return data
    except httpx.HTTPError as exc:
        logger.error("Failed to fetch model info: %s", exc)
        return {"error": str(exc), "data": []}


async def wait_for_vllm(max_attempts: int = 10, delay: float = 5.0) -> None:
    """
    Wait for the vLLM server to become healthy on startup.

    Retries `max_attempts` times with `delay` seconds between each attempt.
    Raises ConnectionError if the server does not become healthy.
    """
    for attempt in range(1, max_attempts + 1):
        healthy = await check_vllm_health()
        if healthy:
            logger.info("vLLM is healthy (attempt %d/%d)", attempt, max_attempts)
            return

        if attempt < max_attempts:
            logger.warning(
                "vLLM not ready (attempt %d/%d), retrying in %.0fs...",
                attempt,
                max_attempts,
                delay,
            )
            await asyncio.sleep(delay)

    raise ConnectionError(
        f"vLLM server not ready after {max_attempts} attempts "
        f"({max_attempts * delay:.0f}s). "
        f"Check that the vLLM container is running and the model is loaded."
    )
