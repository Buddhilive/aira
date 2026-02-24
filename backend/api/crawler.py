"""
REST API endpoints for web crawling operations.

Provides endpoints to start crawls, stream progress via SSE,
cancel tasks, and manage crawled data.
"""

import asyncio
import json
from typing import Optional, Dict, Any
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Query
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, HttpUrl
from sqlalchemy import select, desc, func
from sqlalchemy.ext.asyncio import AsyncSession

from db.database import get_db
from db.models import CrawlData
from services.crawler import crawler_service
from services.task_manager import task_manager


# ============================================================================
# Pydantic Models
# ============================================================================


class CrawlRequest(BaseModel):
    """Request to start a new crawl"""

    url: HttpUrl

    class Config:
        json_schema_extra = {"example": {"url": "https://example.com"}}


class CrawlResponse(BaseModel):
    """Response when crawl is started"""

    task_id: str
    message: str
    stream_url: str

    class Config:
        json_schema_extra = {
            "example": {
                "task_id": "123e4567-e89b-12d3-a456-426614174000",
                "message": "Crawl task started",
                "stream_url": "/api/crawl/123e4567-e89b-12d3-a456-426614174000/stream",
            }
        }


class TaskStatusResponse(BaseModel):
    """Current task status"""

    task_id: str
    url: str
    status: str
    created_at: datetime
    result_data_id: Optional[int] = None
    error: Optional[str] = None


class CrawlDataResponse(BaseModel):
    """Crawled data response"""

    id: int
    url: str
    markdown: Optional[str]
    crawl_metadata: Optional[Dict[str, Any]]
    created_at: datetime

    class Config:
        from_attributes = True  # For SQLAlchemy model conversion


class CrawlDataListResponse(BaseModel):
    """List of crawled data"""

    total: int
    data: list[CrawlDataResponse]


# ============================================================================
# Router
# ============================================================================

router = APIRouter(prefix="/api/crawl", tags=["crawler"])


# ============================================================================
# Endpoints
# ============================================================================


@router.post("/", response_model=CrawlResponse)
async def start_crawl(request: CrawlRequest, db: AsyncSession = Depends(get_db)):
    """
    Start a new crawl task.

    Args:
        request: CrawlRequest with URL to crawl
        db: Database session

    Returns:
        CrawlResponse with task_id and stream_url
    """
    url = str(request.url)

    # Create task
    task_id = await task_manager.create_task(url)

    # Start background crawl task
    task = asyncio.create_task(crawler_service.crawl_url(task_id, url, db))
    await task_manager.set_task_handle(task_id, task)

    return CrawlResponse(
        task_id=task_id,
        message="Crawl task started",
        stream_url=f"/api/crawl/{task_id}/stream",
    )


@router.get("/{task_id}/stream")
async def stream_progress(task_id: str):
    """
    SSE endpoint for real-time progress updates.

    Client connects and receives JSON events until task completes.

    Args:
        task_id: UUID of the task

    Returns:
        StreamingResponse with text/event-stream content

    Raises:
        HTTPException: 404 if task not found
    """
    task_info = await task_manager.get_task(task_id)
    if not task_info:
        raise HTTPException(status_code=404, detail="Task not found")

    async def event_generator():
        """Generate SSE events from progress queue"""
        try:
            # Send initial connection message
            yield f"data: {json.dumps({'type': 'connected', 'message': 'Connected to progress stream'})}\n\n"

            while True:
                # Check if task is done
                task_info = await task_manager.get_task(task_id)
                if not task_info:
                    break

                # Get progress message with timeout
                try:
                    message = await asyncio.wait_for(
                        task_info.progress_queue.get(), timeout=30.0
                    )

                    # Send message as SSE event
                    yield f"data: {json.dumps(message.to_dict())}\n\n"

                    # Break if task is complete/failed/cancelled
                    if message.type in ["complete", "error"]:
                        break

                except asyncio.TimeoutError:
                    # Send keepalive
                    yield f": keepalive\n\n"

        except asyncio.CancelledError:
            # Client disconnected
            pass
        finally:
            # Send final message
            yield f"data: {json.dumps({'type': 'disconnected', 'message': 'Stream closed'})}\n\n"

    return StreamingResponse(
        event_generator(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",  # Disable nginx buffering
        },
    )


@router.delete("/{task_id}")
async def cancel_crawl(task_id: str):
    """
    Cancel a running crawl task.

    Args:
        task_id: UUID of the task

    Returns:
        Success message

    Raises:
        HTTPException: 400 if task cannot be cancelled, 404 if not found
    """
    success = await task_manager.cancel_task(task_id)
    if not success:
        raise HTTPException(
            status_code=400,
            detail="Task cannot be cancelled (not found or already completed)",
        )

    return {"message": "Task cancelled successfully"}


@router.get("/{task_id}/status", response_model=TaskStatusResponse)
async def get_task_status(task_id: str):
    """
    Get current status of a crawl task.

    Args:
        task_id: UUID of the task

    Returns:
        TaskStatusResponse with current task info

    Raises:
        HTTPException: 404 if task not found
    """
    task_info = await task_manager.get_task(task_id)
    if not task_info:
        raise HTTPException(status_code=404, detail="Task not found")

    return TaskStatusResponse(
        task_id=task_info.task_id,
        url=task_info.url,
        status=task_info.status.value,
        created_at=task_info.created_at,
        result_data_id=task_info.result_data_id,
        error=task_info.error,
    )


@router.get("/data", response_model=CrawlDataListResponse)
async def list_crawl_data(
    skip: int = Query(0, ge=0),
    limit: int = Query(50, ge=1, le=100),
    db: AsyncSession = Depends(get_db),
):
    """
    List all crawled data with pagination.

    Args:
        skip: Number of records to skip
        limit: Maximum number of records to return (1-100)
        db: Database session

    Returns:
        CrawlDataListResponse with total count and data array
    """
    # Count total
    count_query = select(func.count(CrawlData.id))
    total_result = await db.execute(count_query)
    total = total_result.scalar()

    # Get paginated data
    query = (
        select(CrawlData)
        .order_by(desc(CrawlData.created_at))
        .offset(skip)
        .limit(limit)
    )
    result = await db.execute(query)
    data = result.scalars().all()

    return CrawlDataListResponse(
        total=total, data=[CrawlDataResponse.model_validate(item) for item in data]
    )


@router.get("/data/{data_id}", response_model=CrawlDataResponse)
async def get_crawl_data(data_id: int, db: AsyncSession = Depends(get_db)):
    """
    Get specific crawled data by ID.

    Args:
        data_id: CrawlData table ID
        db: Database session

    Returns:
        CrawlDataResponse with full data

    Raises:
        HTTPException: 404 if data not found
    """
    query = select(CrawlData).where(CrawlData.id == data_id)
    result = await db.execute(query)
    data = result.scalar_one_or_none()

    if not data:
        raise HTTPException(status_code=404, detail="Crawl data not found")

    return CrawlDataResponse.model_validate(data)


@router.delete("/data/{data_id}")
async def delete_crawl_data(data_id: int, db: AsyncSession = Depends(get_db)):
    """
    Delete crawled data by ID.

    Args:
        data_id: CrawlData table ID
        db: Database session

    Returns:
        Success message

    Raises:
        HTTPException: 404 if data not found
    """
    query = select(CrawlData).where(CrawlData.id == data_id)
    result = await db.execute(query)
    data = result.scalar_one_or_none()

    if not data:
        raise HTTPException(status_code=404, detail="Crawl data not found")

    await db.delete(data)
    await db.commit()

    return {"message": "Crawl data deleted successfully"}
