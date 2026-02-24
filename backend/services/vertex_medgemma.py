"""
Vertex AI MedGemma client — drop-in replacement for medgemma.py.

Uses Google Cloud Vertex AI Model Garden to serve MedGemma
for teams without local GPU access. Set USE_VERTEX=true to activate.

Exposes the same interface as medgemma.py:
    - chat_completion(messages, temperature, max_tokens) -> str
    - chat_completion_stream(messages, temperature, max_tokens) -> AsyncGenerator
    - async_stream_chat(messages, system) -> AsyncGenerator
    - check_vllm_health() -> bool
    - get_model_info() -> dict
    - wait_for_vllm()
"""

from __future__ import annotations

import asyncio
import logging
from typing import AsyncGenerator

from google.cloud import aiplatform
from google.protobuf import json_format
from google.protobuf.struct_pb2 import Value

from config import settings

logger = logging.getLogger(__name__)

# ── Vertex AI initialization ───────────────────────────────────────────────

_initialized = False


def _ensure_init() -> None:
    """Initialize Vertex AI SDK once."""
    global _initialized
    if not _initialized:
        aiplatform.init(
            project=settings.gcp_project_id,
            location=settings.gcp_location,
        )
        logger.info(
            "Vertex AI initialized (project=%s, location=%s)",
            settings.gcp_project_id,
            settings.gcp_location,
        )
        _initialized = True


def _get_endpoint() -> aiplatform.Endpoint:
    """Get or create the Vertex AI endpoint handle."""
    _ensure_init()
    return aiplatform.Endpoint(settings.vertex_endpoint_id)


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
    """Non-streaming chat completion via Vertex AI."""
    endpoint = _get_endpoint()

    payload = {
        "messages": messages,
        "temperature": temperature,
        "max_tokens": max_tokens or 2048,
        "stream": False,
    }

    try:
        # Run the synchronous predict in a thread pool
        response = await asyncio.to_thread(
            endpoint.predict,
            instances=[json_format.ParseDict(payload, Value())],
        )

        # Parse Vertex AI response
        predictions = response.predictions
        if predictions and len(predictions) > 0:
            prediction = predictions[0]
            if isinstance(prediction, str):
                return prediction
            elif isinstance(prediction, dict):
                return prediction.get("content", prediction.get("text", str(prediction)))
            return str(prediction)

        logger.warning("Empty response from Vertex AI endpoint")
        return ""

    except Exception as exc:
        logger.error("Vertex AI chat_completion failed: %s", exc)
        raise


async def chat_completion_stream(
    messages: list[dict[str, str]],
    temperature: float = 0.3,
    max_tokens: int | None = 2048,
) -> AsyncGenerator[str, None]:
    """
    Streaming chat completion via Vertex AI.

    Note: Vertex AI Model Garden doesn't natively support SSE streaming
    for all model types. This simulates streaming by chunking the full
    response into word-level tokens for a streaming UX.
    """
    # Get the full response
    content = await chat_completion(messages, temperature, max_tokens)

    # Simulate streaming by yielding word-by-word
    words = content.split(" ")
    for i, word in enumerate(words):
        if i > 0:
            yield " "
        yield word
        # Small delay for natural streaming feel
        await asyncio.sleep(0.02)


async def async_stream_chat(
    messages: list[dict[str, str]],
    system: str = MEDICAL_SYSTEM_PROMPT,
) -> AsyncGenerator[str, None]:
    """
    Stream chunks from Vertex AI with a prepended system prompt.

    Drop-in replacement for medgemma.async_stream_chat.
    """
    full_messages = [{"role": "system", "content": system}] + messages
    logger.debug(
        "async_stream_chat (Vertex): %d messages (including system)",
        len(full_messages),
    )

    async for token in chat_completion_stream(full_messages):
        yield token


# ── Health check functions ──────────────────────────────────────────────────


async def check_vllm_health() -> bool:
    """Check if the Vertex AI endpoint is reachable and deployed."""
    try:
        endpoint = _get_endpoint()
        # Verify endpoint exists and has deployed models
        deployed = await asyncio.to_thread(lambda: endpoint.gca_resource.deployed_models)
        is_healthy = len(deployed) > 0
        logger.info("Vertex AI health check: %s", "healthy" if is_healthy else "no models deployed")
        return is_healthy
    except Exception as exc:
        logger.warning("Vertex AI health check failed: %s", exc)
        return False


async def get_model_info() -> dict:
    """Get information about the deployed Vertex AI model."""
    try:
        endpoint = _get_endpoint()
        resource = await asyncio.to_thread(lambda: endpoint.gca_resource)
        deployed_models = resource.deployed_models

        models = []
        for dm in deployed_models:
            models.append(
                {
                    "id": dm.model,
                    "display_name": dm.display_name,
                    "dedicated_resources": str(dm.dedicated_resources) if dm.dedicated_resources else None,
                }
            )

        return {
            "provider": "vertex_ai",
            "endpoint_id": settings.vertex_endpoint_id,
            "project": settings.gcp_project_id,
            "location": settings.gcp_location,
            "deployed_models": models,
        }
    except Exception as exc:
        logger.error("Failed to get Vertex AI model info: %s", exc)
        return {"provider": "vertex_ai", "error": str(exc)}


async def wait_for_vllm(max_attempts: int = 10, delay: float = 5.0) -> None:
    """
    Wait for Vertex AI endpoint to be ready.

    Unlike local vLLM, Vertex endpoints are usually always-on, but this
    validates the connection and SDK setup.
    """
    for attempt in range(1, max_attempts + 1):
        healthy = await check_vllm_health()
        if healthy:
            logger.info("Vertex AI endpoint ready (attempt %d/%d)", attempt, max_attempts)
            return

        if attempt < max_attempts:
            logger.warning(
                "Vertex AI not ready (attempt %d/%d), retrying in %.0fs...",
                attempt,
                max_attempts,
                delay,
            )
            await asyncio.sleep(delay)

    raise ConnectionError(
        f"Vertex AI endpoint not ready after {max_attempts} attempts. "
        f"Check endpoint ID '{settings.vertex_endpoint_id}' and GCP credentials."
    )
