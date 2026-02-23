"""
Ingestion router — FastAPI endpoints for triggering journal crawls,
checking task status, and querying ChromaDB collection stats.

Endpoints:
    POST /ingest/all              — trigger full crawl (all journals)
    POST /ingest/{journal_key}    — trigger single journal crawl
    GET  /ingest/status/{job_id}  — check Celery task status
    GET  /ingest/stats            — ChromaDB collection statistics
"""

from __future__ import annotations

import logging
from typing import Any

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, Field

router = APIRouter(prefix="/ingest")
logger = logging.getLogger(__name__)

# ── Response Models ─────────────────────────────────────────────────────────


class TaskResponse(BaseModel):
    """Returned when a background task is queued."""

    job_id: str
    status: str = "PENDING"
    message: str = ""


class TaskStatusResponse(BaseModel):
    """Returned when checking a background task's status."""

    job_id: str
    status: str
    result: dict[str, Any] | None = None


class CollectionStatsResponse(BaseModel):
    """ChromaDB collection statistics."""

    collection_name: str
    total_chunks: int
    per_journal: dict[str, int] = Field(default_factory=dict)
    counts_exact: bool = True


# ── POST /ingest/all ────────────────────────────────────────────────────────


@router.post("/all", response_model=TaskResponse)
async def trigger_full_crawl():
    """
    Trigger a full crawl of all 10 journal sources.

    The crawl runs asynchronously via Celery. Use the returned ``job_id``
    with ``GET /ingest/status/{job_id}`` to monitor progress.
    """
    try:
        from tasks.crawl_tasks import run_full_crawl_task

        task = run_full_crawl_task.delay()
        logger.info("Full crawl task queued: %s", task.id)
        return TaskResponse(
            job_id=task.id,
            status="PENDING",
            message="Full journal crawl queued for all sources.",
        )
    except Exception as exc:
        logger.error("Failed to queue full crawl: %s", exc)
        raise HTTPException(
            status_code=503,
            detail=(
                "Failed to queue full crawl job. "
                f"Is Redis running? Error: {exc}"
            ),
        )


# ── POST /ingest/{journal_key} ─────────────────────────────────────────────


@router.post("/{journal_key}", response_model=TaskResponse)
async def trigger_journal_crawl(journal_key: str):
    """
    Trigger a crawl for a single journal source.

    Args:
        journal_key: Must be one of the keys in JOURNAL_SOURCES
                     (e.g. ``plos_medicine``, ``bmc_medicine``, ``pmc_oa``).
    """
    from services.crawler import JOURNAL_SOURCES

    if journal_key not in JOURNAL_SOURCES:
        raise HTTPException(
            status_code=404,
            detail=(
                f"Unknown journal key '{journal_key}'. "
                f"Valid keys: {list(JOURNAL_SOURCES.keys())}"
            ),
        )

    try:
        from tasks.crawl_tasks import run_journal_crawl_task

        task = run_journal_crawl_task.delay(source_key=journal_key)
        journal_name = JOURNAL_SOURCES[journal_key].get("journal_name", journal_key)
        logger.info("Journal crawl queued for '%s': %s", journal_key, task.id)
        return TaskResponse(
            job_id=task.id,
            status="PENDING",
            message=f"Crawl queued for {journal_name}.",
        )
    except Exception as exc:
        logger.error("Failed to queue journal crawl for '%s': %s", journal_key, exc)
        raise HTTPException(
            status_code=503,
            detail=(
                f"Failed to queue crawl job for '{journal_key}'. "
                f"Is Redis running? Error: {exc}"
            ),
        )


# ── GET /ingest/status/{job_id} ────────────────────────────────────────────


@router.get("/status/{job_id}", response_model=TaskStatusResponse)
async def get_task_status(job_id: str):
    """
    Check the status of a crawl or embed Celery task.

    Returns the task status and, if complete, the full result payload.
    """
    try:
        from tasks.crawl_tasks import celery_app

        result = celery_app.AsyncResult(job_id)
        response = TaskStatusResponse(
            job_id=job_id,
            status=result.status,
            result=None,
        )

        if result.ready():
            try:
                if result.successful():
                    response.result = (
                        result.result
                        if isinstance(result.result, dict)
                        else {"output": str(result.result)}
                    )
                else:
                    response.result = {"error": str(result.result)}
            except Exception:
                response.result = {"error": "Could not serialize result"}

        return response

    except Exception as exc:
        logger.error("Failed to check task status for %s: %s", job_id, exc)
        raise HTTPException(
            status_code=500,
            detail=f"Failed to check task status: {exc}",
        )


# ── GET /ingest/stats ──────────────────────────────────────────────────────


@router.get("/stats", response_model=CollectionStatsResponse)
async def get_collection_stats():
    """
    Return ChromaDB collection statistics.

    Includes total chunk count and per-journal breakdown.
    """
    try:
        from services.embedder import get_collection_stats

        stats = get_collection_stats()
        return CollectionStatsResponse(
            collection_name=stats.get("collection_name", ""),
            total_chunks=stats.get("total_chunks", 0),
            per_journal=stats.get("per_journal", {}),
            counts_exact=stats.get("counts_exact", True),
        )
    except Exception as exc:
        logger.error("Failed to get collection stats: %s", exc)
        raise HTTPException(
            status_code=500,
            detail=f"Failed to retrieve collection stats: {exc}",
        )
