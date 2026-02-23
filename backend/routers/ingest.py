"""
Ingestion router.

Provides endpoints to trigger crawl jobs, embedding jobs,
and check their status via Celery.
"""

from __future__ import annotations

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, Field

router = APIRouter(prefix="/ingest")


class CrawlRequest(BaseModel):
    urls: list[str] = Field(..., description="List of URLs to crawl", min_length=1)
    max_pages: int = Field(default=10, ge=1, le=100)


class EmbedRequest(BaseModel):
    task_id: str | None = Field(
        default=None,
        description="Crawl task ID whose output to embed. If None, embed all pending.",
    )


class TaskResponse(BaseModel):
    task_id: str
    status: str
    message: str


class TaskStatusResponse(BaseModel):
    task_id: str
    status: str
    result: dict | None = None


@router.post("/crawl", response_model=TaskResponse)
async def trigger_crawl(request: CrawlRequest):
    """Trigger an async crawl job via Celery."""
    try:
        from tasks.crawl_tasks import crawl_urls_task

        task = crawl_urls_task.delay(
            urls=request.urls,
            max_pages=request.max_pages,
        )
        return TaskResponse(
            task_id=task.id,
            status="PENDING",
            message=f"Crawl job queued for {len(request.urls)} URL(s).",
        )
    except Exception as e:
        raise HTTPException(
            status_code=503,
            detail=f"Failed to queue crawl job. Is Redis running? Error: {str(e)}",
        )


@router.post("/embed", response_model=TaskResponse)
async def trigger_embed(request: EmbedRequest):
    """Trigger an embedding job via Celery."""
    try:
        from tasks.crawl_tasks import embed_documents_task

        task = embed_documents_task.delay(task_id=request.task_id)
        return TaskResponse(
            task_id=task.id,
            status="PENDING",
            message="Embedding job queued.",
        )
    except Exception as e:
        raise HTTPException(
            status_code=503,
            detail=f"Failed to queue embed job. Error: {str(e)}",
        )


@router.get("/status/{task_id}", response_model=TaskStatusResponse)
async def get_task_status(task_id: str):
    """Check the status of a crawl or embed task."""
    try:
        from tasks.crawl_tasks import celery_app

        result = celery_app.AsyncResult(task_id)
        response = TaskStatusResponse(
            task_id=task_id,
            status=result.status,
            result=None,
        )
        if result.ready():
            try:
                response.result = (
                    result.result
                    if isinstance(result.result, dict)
                    else {"output": str(result.result)}
                )
            except Exception:
                response.result = {"error": "Could not serialize result"}
        return response
    except Exception as e:
        raise HTTPException(
            status_code=500,
            detail=f"Failed to check task status: {str(e)}",
        )
