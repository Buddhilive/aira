"""
REST API endpoints for vector embedding operations.

Provides endpoints to embed crawled data, stream progress via SSE,
cancel tasks, and manage embeddings.
"""

import asyncio
import json
from typing import Optional, Dict, Any
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Path
from fastapi.responses import StreamingResponse
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from db.database import get_db
from db.models import CrawlData
from services.embedding import embedding_service
from services.task_manager import task_manager
from services.vector_store import vector_store_service


# ============================================================================
# Pydantic Models
# ============================================================================


class EmbedResponse(BaseModel):
    """Response when embedding task is started"""

    task_id: str
    data_id: int
    message: str
    stream_url: str

    class Config:
        json_schema_extra = {
            "example": {
                "task_id": "123e4567-e89b-12d3-a456-426614174000",
                "data_id": 42,
                "message": "Embedding task started",
                "stream_url": "/api/vector/stream/123e4567-e89b-12d3-a456-426614174000",
            }
        }


class EmbeddingStatsResponse(BaseModel):
    """Statistics about embeddings in ChromaDB"""

    total_embeddings: int
    collection_name: str
    persist_directory: str


class CrawlDataEmbeddingStatus(BaseModel):
    """CrawlData with embedding status"""

    id: int
    url: str
    is_embedded: bool
    embedded_at: Optional[datetime]
    embedding_chunk_count: Optional[int]
    created_at: datetime

    class Config:
        from_attributes = True


# ============================================================================
# Router
# ============================================================================

router = APIRouter(prefix="/api/vector", tags=["vector"])


# ============================================================================
# Endpoints
# ============================================================================


@router.post("/embed/{data_id}", response_model=EmbedResponse)
async def start_embedding(
    data_id: int = Path(..., gt=0, description="CrawlData ID to embed"),
    db: AsyncSession = Depends(get_db)
):
    """
    Start an embedding task for crawled data.

    Args:
        data_id: CrawlData table ID
        db: Database session

    Returns:
        EmbedResponse with task_id and stream_url

    Raises:
        HTTPException: 404 if data_id not found, 400 if no markdown content
    """
    # Verify data exists
    query = select(CrawlData).where(CrawlData.id == data_id)
    result = await db.execute(query)
    crawl_data = result.scalar_one_or_none()

    if not crawl_data:
        raise HTTPException(status_code=404, detail=f"CrawlData with id {data_id} not found")

    if not crawl_data.markdown:
        raise HTTPException(
            status_code=400,
            detail=f"CrawlData {data_id} has no markdown content to embed"
        )

    # Create task (using URL as task identifier in task_manager)
    task_id = await task_manager.create_task(f"embed_data_{data_id}")

    # Start background embedding task
    task = asyncio.create_task(
        embedding_service.embed_crawl_data(task_id, data_id, db)
    )
    await task_manager.set_task_handle(task_id, task)

    return EmbedResponse(
        task_id=task_id,
        data_id=data_id,
        message="Embedding task started",
        stream_url=f"/api/vector/stream/{task_id}"
    )


@router.get("/stream/{task_id}")
async def stream_embedding_progress(task_id: str):
    """
    SSE endpoint for real-time embedding progress updates.

    Client connects and receives JSON events until task completes.

    Args:
        task_id: UUID of the embedding task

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
            yield f"data: {json.dumps({'type': 'connected', 'message': 'Connected to embedding progress stream'})}\n\n"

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


@router.delete("/tasks/{task_id}")
async def cancel_embedding_task(task_id: str):
    """
    Cancel a running embedding task.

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
            detail="Task cannot be cancelled (not found or already completed)"
        )

    return {"message": "Embedding task cancelled successfully"}


@router.delete("/data/{data_id}")
async def delete_embeddings(
    data_id: int = Path(..., gt=0, description="CrawlData ID"),
    db: AsyncSession = Depends(get_db)
):
    """
    Delete embeddings for a specific CrawlData entry.

    This removes embeddings from ChromaDB and updates the database status.
    Does NOT delete the CrawlData entry itself.

    Args:
        data_id: CrawlData table ID
        db: Database session

    Returns:
        Success message with deletion count

    Raises:
        HTTPException: 404 if data not found
    """
    # Verify data exists
    query = select(CrawlData).where(CrawlData.id == data_id)
    result = await db.execute(query)
    crawl_data = result.scalar_one_or_none()

    if not crawl_data:
        raise HTTPException(status_code=404, detail=f"CrawlData with id {data_id} not found")

    # Delete from ChromaDB
    deleted_count = await vector_store_service.delete_by_data_id(data_id)

    # Update database status
    crawl_data.is_embedded = False
    crawl_data.embedded_at = None
    crawl_data.embedding_chunk_count = None

    await db.commit()

    return {
        "message": "Embeddings deleted successfully",
        "data_id": data_id,
        "embeddings_deleted": deleted_count
    }


@router.get("/stats", response_model=EmbeddingStatsResponse)
async def get_embedding_stats():
    """
    Get statistics about the embedding collection.

    Returns:
        EmbeddingStatsResponse with collection info
    """
    return EmbeddingStatsResponse(
        total_embeddings=vector_store_service.get_collection_count(),
        collection_name=vector_store_service.collection_name,
        persist_directory=vector_store_service.persist_directory
    )


@router.get("/data/{data_id}/status", response_model=CrawlDataEmbeddingStatus)
async def get_embedding_status(
    data_id: int = Path(..., gt=0, description="CrawlData ID"),
    db: AsyncSession = Depends(get_db)
):
    """
    Get embedding status for a specific CrawlData entry.

    Args:
        data_id: CrawlData table ID
        db: Database session

    Returns:
        CrawlDataEmbeddingStatus with embedding info

    Raises:
        HTTPException: 404 if data not found
    """
    query = select(CrawlData).where(CrawlData.id == data_id)
    result = await db.execute(query)
    crawl_data = result.scalar_one_or_none()

    if not crawl_data:
        raise HTTPException(status_code=404, detail=f"CrawlData with id {data_id} not found")

    return CrawlDataEmbeddingStatus.model_validate(crawl_data)
