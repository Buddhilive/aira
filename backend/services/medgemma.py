"""
MedGemma local inference via llama-cpp-python.

Loads a quantised GGUF model from the local filesystem and provides both
streaming and non-streaming chat completion.  llama-cpp-python is
synchronous, so all inference runs via ``asyncio.to_thread`` /
``run_in_executor`` to avoid blocking the FastAPI event loop.
"""

from __future__ import annotations

import asyncio
import logging
from typing import AsyncGenerator

from llama_cpp import Llama

from config import settings

logger = logging.getLogger(__name__)

# ── Singleton model ────────────────────────────────────────────────────────

_model: Llama | None = None


def get_model() -> Llama:
    """Load or return the singleton Llama GGUF model."""
    global _model
    if _model is None:
        logger.info(
            "Loading GGUF model (path=%s, n_ctx=%d, n_gpu_layers=%d, n_threads=%d)",
            settings.model_path,
            settings.n_ctx,
            settings.n_gpu_layers,
            settings.n_threads,
        )
        _model = Llama(
            model_path=settings.model_path,
            n_ctx=settings.n_ctx,
            n_gpu_layers=settings.n_gpu_layers,
            n_threads=settings.n_threads,
            verbose=False,
        )
        logger.info("GGUF model loaded successfully")
    return _model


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


# ── Chat completion functions ───────────────────────────────────────────────


async def chat_completion(
    messages: list[dict[str, str]],
    temperature: float = 0.3,
    max_tokens: int | None = 2048,
) -> str:
    """Non-streaming chat completion via llama-cpp-python."""
    model = get_model()

    response = await asyncio.to_thread(
        model.create_chat_completion,
        messages=messages,
        temperature=temperature,
        max_tokens=max_tokens or 2048,
        stream=False,
    )
    return response["choices"][0]["message"]["content"] or ""


async def chat_completion_stream(
    messages: list[dict[str, str]],
    temperature: float = 0.3,
    max_tokens: int | None = 2048,
) -> AsyncGenerator[str, None]:
    """Streaming chat completion. Yields token strings as they are generated."""
    model = get_model()
    queue: asyncio.Queue[str | None] = asyncio.Queue()
    loop = asyncio.get_running_loop()

    def _generate() -> None:
        """Run synchronous llama-cpp generation in a thread."""
        try:
            for chunk in model.create_chat_completion(
                messages=messages,
                temperature=temperature,
                max_tokens=max_tokens or 2048,
                stream=True,
            ):
                delta = chunk["choices"][0].get("delta", {})
                content = delta.get("content", "")
                if content:
                    loop.call_soon_threadsafe(queue.put_nowait, content)
        finally:
            loop.call_soon_threadsafe(queue.put_nowait, None)

    loop.run_in_executor(None, _generate)

    while True:
        token = await queue.get()
        if token is None:
            break
        yield token


async def async_stream_chat(
    messages: list[dict[str, str]],
    system: str = MEDICAL_SYSTEM_PROMPT,
) -> AsyncGenerator[str, None]:
    """
    Stream tokens with a prepended system prompt.

    This is the primary interface used by the RAG agent's answer_generator.
    """
    full_messages = [{"role": "system", "content": system}] + messages
    logger.debug(
        "async_stream_chat: %d messages (including system), model=%s",
        len(full_messages),
        settings.model_name,
    )

    async for token in chat_completion_stream(full_messages):
        yield token


# ── Health & readiness checks ───────────────────────────────────────────────


async def check_vllm_health() -> bool:
    """Return True if the GGUF model is loaded in memory."""
    try:
        return _model is not None or get_model() is not None
    except Exception:
        return False


async def get_model_info() -> dict:
    """Return metadata about the loaded model."""
    return {
        "data": [{"id": settings.model_name, "object": "model"}],
        "provider": "llama-cpp-python",
        "model_path": settings.model_path,
        "n_ctx": settings.n_ctx,
        "n_gpu_layers": settings.n_gpu_layers,
    }


async def wait_for_vllm(max_attempts: int = 3, delay: float = 2.0) -> None:
    """Attempt to load the GGUF model, retrying on failure."""
    for attempt in range(1, max_attempts + 1):
        try:
            get_model()
            logger.info("Model ready (attempt %d/%d)", attempt, max_attempts)
            return
        except Exception as exc:
            if attempt == max_attempts:
                raise ConnectionError(
                    f"Failed to load GGUF model after {max_attempts} attempts: {exc}"
                ) from exc
            logger.warning(
                "Model load failed (attempt %d/%d): %s",
                attempt,
                max_attempts,
                exc,
            )
            await asyncio.sleep(delay)
