"""
REST API endpoints for ChromaDB management.

Provides upload, import progress streaming (SSE), stats, and delete endpoints.
"""

import asyncio
import json
import uuid
from pathlib import Path
from typing import Optional, Any

from fastapi import APIRouter, HTTPException, UploadFile, File
from fastapi.responses import StreamingResponse
from pydantic import BaseModel

from services.chroma_manager import chroma_manager
from services.task_manager import task_manager, ProgressMessage

UPLOAD_DIR = Path("./uploads")
MAX_UPLOAD_SIZE = 5 * 1024 * 1024 * 1024  # 5 GB
ALLOWED_EXTENSIONS = {".tar.gz", ".tgz"}
CHUNK_SIZE = 64 * 1024  # 64 KB


# ── Pydantic schemas ─────────────────────────────────────────────


class UploadResponse(BaseModel):
    task_id: str
    message: str
    stream_url: str
    filename: str


class StatsResponse(BaseModel):
    persist_directory: str
    collections: list
    total_documents: int
    has_data: bool
    disk_size_mb: float
    error: Optional[str] = None


class DeleteResponse(BaseModel):
    message: str
    previous_documents: int


class SearchRequest(BaseModel):
    query_embeddings: list[float]
    n_results: int = 5


class SearchResult(BaseModel):
    document: str
    metadata: dict[str, Any]
    distance: float


class SearchResponse(BaseModel):
    results: list[SearchResult]
    total: int


# ── Router ────────────────────────────────────────────────────────

router = APIRouter(prefix="/api/chroma", tags=["chroma"])


@router.post("/upload", response_model=UploadResponse)
async def upload_archive(file: UploadFile = File(...)):
    """
    Upload a .tar.gz archive and begin the import process.

    The file is streamed to disk in 64 KB chunks, then a background task
    validates, extracts, and replaces the ChromaDB data directory.
    """
    if chroma_manager._upload_in_progress:
        raise HTTPException(
            status_code=409,
            detail="An import is already in progress. Please wait for it to complete.",
        )

    filename = file.filename or "upload.tar.gz"
    if not any(filename.endswith(ext) for ext in ALLOWED_EXTENSIONS):
        raise HTTPException(
            status_code=400,
            detail=f"Invalid file type. Expected one of: {', '.join(ALLOWED_EXTENSIONS)}",
        )

    # Stream upload to disk
    UPLOAD_DIR.mkdir(parents=True, exist_ok=True)
    upload_id = str(uuid.uuid4())[:8]
    file_path = UPLOAD_DIR / f"{upload_id}_{filename}"

    total_bytes = 0
    try:
        with open(file_path, "wb") as f:
            while chunk := await file.read(CHUNK_SIZE):
                total_bytes += len(chunk)
                if total_bytes > MAX_UPLOAD_SIZE:
                    f.close()
                    file_path.unlink(missing_ok=True)
                    raise HTTPException(
                        status_code=413,
                        detail=f"File too large. Maximum size: {MAX_UPLOAD_SIZE // (1024 ** 3)} GB",
                    )
                f.write(chunk)
    except HTTPException:
        raise
    except Exception as e:
        file_path.unlink(missing_ok=True)
        raise HTTPException(status_code=500, detail=f"Upload failed: {e}")

    # Create task and start background import
    task_id = await task_manager.create_task(f"import_{filename}")

    await task_manager.send_progress(
        task_id,
        ProgressMessage(
            type="progress",
            message=f"Upload complete ({total_bytes / (1024 * 1024):.1f} MB). Starting import...",
            data={
                "filename": filename,
                "size_mb": round(total_bytes / (1024 * 1024), 2),
                "percent": 2,
            },
        ),
    )

    task = asyncio.create_task(chroma_manager.import_archive(task_id, file_path))
    await task_manager.set_task_handle(task_id, task)

    return UploadResponse(
        task_id=task_id,
        message="Upload received. Import started.",
        stream_url=f"/api/chroma/stream/{task_id}",
        filename=filename,
    )


@router.get("/stream/{task_id}")
async def stream_import_progress(task_id: str):
    """SSE endpoint for real-time import progress."""
    task_info = await task_manager.get_task(task_id)
    if not task_info:
        raise HTTPException(status_code=404, detail="Task not found")

    async def event_generator():
        try:
            yield f"data: {json.dumps({'type': 'connected', 'message': 'Connected to import progress stream'})}\n\n"

            while True:
                task_info = await task_manager.get_task(task_id)
                if not task_info:
                    break

                try:
                    message = await asyncio.wait_for(
                        task_info.progress_queue.get(), timeout=30.0
                    )
                    yield f"data: {json.dumps(message.to_dict())}\n\n"

                    if message.type in ("complete", "error"):
                        break
                except asyncio.TimeoutError:
                    yield ": keepalive\n\n"

        except asyncio.CancelledError:
            pass
        finally:
            yield f"data: {json.dumps({'type': 'disconnected', 'message': 'Stream closed'})}\n\n"

    return StreamingResponse(
        event_generator(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",
        },
    )


@router.get("/stats", response_model=StatsResponse)
async def get_stats():
    """Get current ChromaDB statistics."""
    stats = chroma_manager.get_stats()
    return StatsResponse(**stats)


@router.delete("/data", response_model=DeleteResponse)
async def clear_database():
    """Delete all ChromaDB data and reinitialize empty."""
    if chroma_manager._upload_in_progress:
        raise HTTPException(
            status_code=409,
            detail="Cannot delete while import is in progress",
        )

    stats = chroma_manager.get_stats()
    previous_count = stats.get("total_documents", 0)

    await chroma_manager.clear_data()

    return DeleteResponse(
        message="ChromaDB data cleared successfully",
        previous_documents=previous_count,
    )


@router.delete("/tasks/{task_id}")
async def cancel_import(task_id: str):
    """Cancel a running import task."""
    success = await task_manager.cancel_task(task_id)
    if not success:
        raise HTTPException(
            status_code=400,
            detail="Task cannot be cancelled (not found or already completed)",
        )
    return {"message": "Import task cancelled"}


@router.post("/search", response_model=SearchResponse)
async def search_documents(request: SearchRequest):
    """
    Search ChromaDB using pre-computed query embeddings.

    Expects embeddings generated by the same model used for indexing
    (Qwen3-Embedding-0.6B or its GGUF variant).
    """
    try:
        collection = chroma_manager.client.get_collection(
            name="pubmed_medical_corpus"
        )
    except Exception:
        raise HTTPException(
            status_code=404,
            detail="Knowledge base collection 'pubmed_medical_corpus' not found. Please import data first.",
        )

    if collection.count() == 0:
        raise HTTPException(
            status_code=404,
            detail="Knowledge base is empty. Please import PubMed data first.",
        )

    try:
        results = collection.query(
            query_embeddings=[request.query_embeddings],
            n_results=min(request.n_results, 20),
            include=["documents", "metadatas", "distances"],
        )
    except Exception as e:
        raise HTTPException(
            status_code=500,
            detail=f"Search failed: {str(e)}",
        )

    search_results: list[SearchResult] = []
    documents = results.get("documents", [[]])[0]
    metadatas = results.get("metadatas", [[]])[0]
    distances = results.get("distances", [[]])[0]

    for doc, meta, dist in zip(documents, metadatas, distances):
        search_results.append(SearchResult(
            document=doc or "",
            metadata=meta or {},
            distance=dist,
        ))

    return SearchResponse(results=search_results, total=len(search_results))
