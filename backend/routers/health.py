"""
Health check router.
Provides connectivity checks for ChromaDB, Redis, and vLLM.
"""

from fastapi import APIRouter
import time
import httpx
import chromadb
import redis.asyncio as aioredis

from config import settings

router = APIRouter()


@router.get("/health")
async def health_check():
    """Returns status of each downstream dependency with latency."""
    start_total = time.perf_counter()
    status = {
        "status": "ok",
        "version": "0.1.0",
        "services": {
            "chromadb": {"connected": False, "latency_ms": 0.0},
            "redis": {"connected": False, "latency_ms": 0.0},
            "vllm": {"connected": False, "latency_ms": 0.0},
        },
    }

    # ChromaDB
    try:
        s = time.perf_counter()
        client = chromadb.PersistentClient(path=settings.chroma_persist_dir)
        client.heartbeat()
        status["services"]["chromadb"]["connected"] = True
        status["services"]["chromadb"]["latency_ms"] = round((time.perf_counter() - s) * 1000, 2)
    except Exception as e:
        status["services"]["chromadb"]["error"] = str(e)
        status["status"] = "degraded"

    # Redis
    try:
        s = time.perf_counter()
        r = aioredis.from_url(settings.redis_url)
        await r.ping()
        await r.aclose()
        status["services"]["redis"]["connected"] = True
        status["services"]["redis"]["latency_ms"] = round((time.perf_counter() - s) * 1000, 2)
    except Exception as e:
        status["services"]["redis"]["error"] = str(e)
        status["status"] = "degraded"

    # vLLM
    try:
        s = time.perf_counter()
        async with httpx.AsyncClient(timeout=5.0) as client:
            resp = await client.get(f"{settings.medgemma_base_url}/models")
            if resp.status_code == 200:
                status["services"]["vllm"]["connected"] = True
                status["services"]["vllm"]["latency_ms"] = round((time.perf_counter() - s) * 1000, 2)
            else:
                status["services"]["vllm"]["error"] = f"HTTP {resp.status_code}"
                status["status"] = "degraded"
    except Exception as e:
        status["services"]["vllm"]["error"] = str(e)
        status["status"] = "degraded"

    status["total_latency_ms"] = round((time.perf_counter() - start_total) * 1000, 2)
    return status
