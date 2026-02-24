"""
Health check router.
Provides connectivity checks for ChromaDB, LLM, and job queue.
"""

import logging
import time

import aiosqlite
import chromadb
from fastapi import APIRouter

from config import settings

router = APIRouter()
logger = logging.getLogger(__name__)


@router.get("/health")
async def health_check():
    """Returns status of each dependency with latency."""
    start_total = time.perf_counter()
    status = {
        "status": "ok",
        "version": "0.1.0",
        "services": {
            "chromadb": {"connected": False, "latency_ms": 0.0},
            "llm": {"loaded": False, "latency_ms": 0.0},
            "job_queue": {"connected": False, "latency_ms": 0.0},
        },
    }

    # ChromaDB
    try:
        s = time.perf_counter()
        client = chromadb.PersistentClient(path=settings.chroma_persist_dir)
        client.heartbeat()
        status["services"]["chromadb"]["connected"] = True
        status["services"]["chromadb"]["latency_ms"] = round(
            (time.perf_counter() - s) * 1000, 2
        )
    except Exception as e:
        status["services"]["chromadb"]["error"] = str(e)
        status["status"] = "degraded"

    # LLM (llama-cpp-python)
    try:
        s = time.perf_counter()
        from services.medgemma import check_vllm_health

        loaded = await check_vllm_health()
        status["services"]["llm"]["loaded"] = loaded
        status["services"]["llm"]["latency_ms"] = round(
            (time.perf_counter() - s) * 1000, 2
        )
        if not loaded:
            status["services"]["llm"]["error"] = "Model not loaded"
            status["status"] = "degraded"
    except Exception as e:
        status["services"]["llm"]["error"] = str(e)
        status["status"] = "degraded"

    # Job queue (SQLite)
    try:
        s = time.perf_counter()
        async with aiosqlite.connect(settings.jobs_db_path) as db:
            await db.execute("SELECT 1")
        status["services"]["job_queue"]["connected"] = True
        status["services"]["job_queue"]["latency_ms"] = round(
            (time.perf_counter() - s) * 1000, 2
        )
    except Exception as e:
        status["services"]["job_queue"]["error"] = str(e)
        status["status"] = "degraded"

    status["total_latency_ms"] = round(
        (time.perf_counter() - start_total) * 1000, 2
    )
    return status
