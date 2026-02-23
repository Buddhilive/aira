"""
Health check router.
Provides connectivity checks for ChromaDB, Redis, and vLLM.
"""

from fastapi import APIRouter
import httpx
import chromadb
import redis.asyncio as aioredis

from config import settings

router = APIRouter()


@router.get("/health")
async def health_check():
    """Returns status of each downstream dependency."""
    status = {
        "status": "ok",
        "services": {
            "chromadb": "unknown",
            "redis": "unknown",
            "vllm": "unknown",
        },
    }

    # ChromaDB
    try:
        client = chromadb.PersistentClient(path=settings.chroma_persist_dir)
        client.heartbeat()
        status["services"]["chromadb"] = "ok"
    except Exception as e:
        status["services"]["chromadb"] = f"error: {str(e)}"
        status["status"] = "degraded"

    # Redis
    try:
        r = aioredis.from_url(settings.redis_url)
        await r.ping()
        await r.aclose()
        status["services"]["redis"] = "ok"
    except Exception as e:
        status["services"]["redis"] = f"error: {str(e)}"
        status["status"] = "degraded"

    # vLLM
    try:
        async with httpx.AsyncClient(timeout=5.0) as client:
            resp = await client.get(f"{settings.medgemma_base_url}/models")
            if resp.status_code == 200:
                status["services"]["vllm"] = "ok"
            else:
                status["services"]["vllm"] = f"error: HTTP {resp.status_code}"
                status["status"] = "degraded"
    except Exception as e:
        status["services"]["vllm"] = f"error: {str(e)}"
        status["status"] = "degraded"

    return status
