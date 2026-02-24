"""
Embedding generation service using LM Studio API.

Processes crawled data, generates embeddings via LM Studio,
and stores them in ChromaDB with progress tracking.
"""

import asyncio
import httpx
from datetime import datetime
from typing import List
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy import select
from langchain_text_splitters import RecursiveCharacterTextSplitter

from db.models import CrawlData
from services.task_manager import task_manager, ProgressMessage, TaskStatus
from services.vector_store import vector_store_service


# Configuration constants
LM_STUDIO_BASE_URL = "http://localhost:1234/v1"
EMBEDDING_MODEL = "mradermacher/Qwen3-Embedding-Medical-0.6B-GGUF"
CHUNK_SIZE = 1000
CHUNK_OVERLAP = 200
REQUEST_TIMEOUT = 30.0  # seconds


class EmbeddingService:
    """
    Service for generating and storing document embeddings.

    Uses LM Studio API for embedding generation and ChromaDB for storage.
    Integrates with task_manager for SSE progress updates.
    """

    def __init__(self):
        # HTTP client configuration
        self.client = httpx.AsyncClient(
            base_url=LM_STUDIO_BASE_URL,
            timeout=REQUEST_TIMEOUT,
            limits=httpx.Limits(max_connections=5)
        )

        # Text splitter for chunking
        self.text_splitter = RecursiveCharacterTextSplitter(
            chunk_size=CHUNK_SIZE,
            chunk_overlap=CHUNK_OVERLAP,
            length_function=len,
            is_separator_regex=False,
        )

    async def generate_embedding(self, text: str) -> List[float]:
        """
        Generate embedding vector for a text chunk.

        Args:
            text: Text to embed

        Returns:
            Embedding vector (list of floats)

        Raises:
            httpx.ConnectError: LM Studio not accessible
            httpx.TimeoutException: Request timeout
            httpx.HTTPStatusError: API error response
        """
        response = await self.client.post(
            "/embeddings",
            json={
                "model": EMBEDDING_MODEL,
                "input": text
            }
        )
        response.raise_for_status()

        data = response.json()

        # OpenAI-compatible API format
        return data["data"][0]["embedding"]

    async def embed_crawl_data(self, task_id: str, data_id: int, db: AsyncSession):
        """
        Main background task to embed crawled data.

        Process:
        1. Load CrawlData from database
        2. Chunk markdown content
        3. Generate embeddings for each chunk via LM Studio
        4. Store in ChromaDB
        5. Update database status
        6. Send progress updates via task_manager

        Args:
            task_id: Task UUID from task_manager
            data_id: CrawlData table ID
            db: Database session

        Raises:
            asyncio.CancelledError: If task is cancelled
            Exception: On any error during embedding
        """
        try:
            # Update status to running
            await task_manager.update_status(task_id, TaskStatus.RUNNING)
            await task_manager.send_progress(
                task_id,
                ProgressMessage(
                    type="status",
                    message=f"Starting embedding for data_id {data_id}"
                )
            )

            # Load crawl data
            await task_manager.send_progress(
                task_id,
                ProgressMessage(type="progress", message="Loading crawl data")
            )

            query = select(CrawlData).where(CrawlData.id == data_id)
            result = await db.execute(query)
            crawl_data = result.scalar_one_or_none()

            if not crawl_data:
                raise ValueError(f"CrawlData with id {data_id} not found")

            if not crawl_data.markdown:
                raise ValueError(f"No markdown content available for data_id {data_id}")

            # Check if already embedded
            if crawl_data.is_embedded:
                await task_manager.send_progress(
                    task_id,
                    ProgressMessage(
                        type="status",
                        message="Data already embedded, will re-embed",
                        data={"previous_embedded_at": crawl_data.embedded_at.isoformat() if crawl_data.embedded_at else None}
                    )
                )
                # Delete existing embeddings
                await vector_store_service.delete_by_data_id(data_id)

            # Check for cancellation
            if await self._check_cancelled(task_id):
                return

            # Chunk the markdown
            await task_manager.send_progress(
                task_id,
                ProgressMessage(type="progress", message="Chunking markdown content")
            )

            chunks = self.text_splitter.split_text(crawl_data.markdown)
            chunk_count = len(chunks)

            if chunk_count == 0:
                raise ValueError("No chunks generated from markdown")

            await task_manager.send_progress(
                task_id,
                ProgressMessage(
                    type="progress",
                    message=f"Split into {chunk_count} chunks",
                    data={
                        "chunk_count": chunk_count,
                        "total_chars": len(crawl_data.markdown),
                        "avg_chunk_size": len(crawl_data.markdown) // chunk_count
                    }
                )
            )

            # Generate embeddings for each chunk
            embeddings_list = []
            documents_list = []
            metadatas_list = []
            ids_list = []

            for idx, chunk in enumerate(chunks):
                # Check for cancellation before each chunk
                if await self._check_cancelled(task_id):
                    return

                await task_manager.send_progress(
                    task_id,
                    ProgressMessage(
                        type="progress",
                        message=f"Embedding chunk {idx + 1}/{chunk_count}",
                        data={
                            "chunk_index": idx,
                            "total_chunks": chunk_count,
                            "progress_percent": int((idx + 1) / chunk_count * 100)
                        }
                    )
                )

                try:
                    # Generate embedding via LM Studio
                    embedding = await self.generate_embedding(chunk)

                    # Prepare data for ChromaDB
                    embeddings_list.append(embedding)
                    documents_list.append(chunk)

                    # Metadata
                    metadata = {
                        "data_id": data_id,
                        "url": crawl_data.url,
                        "chunk_index": idx,
                        "total_chunks": chunk_count,
                        "chunk_size": len(chunk),
                        "source_title": crawl_data.crawl_metadata.get("title", "") if crawl_data.crawl_metadata else "",
                        "created_at": datetime.utcnow().isoformat(),
                    }
                    metadatas_list.append(metadata)

                    # Document ID
                    doc_id = f"{data_id}_chunk_{idx}"
                    ids_list.append(doc_id)

                except httpx.ConnectError:
                    raise Exception(
                        "LM Studio is not running or not accessible at http://localhost:1234. "
                        "Please start LM Studio and load the embedding model."
                    )
                except httpx.TimeoutException:
                    raise Exception(
                        f"Embedding request timed out after {REQUEST_TIMEOUT}s. "
                        "LM Studio may be overloaded or chunk is too large."
                    )
                except httpx.HTTPStatusError as e:
                    error_detail = e.response.text
                    if "model not found" in error_detail.lower():
                        raise Exception(
                            f"Model '{EMBEDDING_MODEL}' not loaded in LM Studio. "
                            "Please load the model and try again."
                        )
                    raise Exception(f"LM Studio API error: {error_detail}")

            # Check for cancellation before storing
            if await self._check_cancelled(task_id):
                return

            # Store in ChromaDB
            await task_manager.send_progress(
                task_id,
                ProgressMessage(type="progress", message="Storing embeddings in ChromaDB")
            )

            await vector_store_service.add_embeddings(
                embeddings=embeddings_list,
                documents=documents_list,
                metadatas=metadatas_list,
                ids=ids_list
            )

            # Update database status
            await task_manager.send_progress(
                task_id,
                ProgressMessage(type="progress", message="Updating database status")
            )

            crawl_data.is_embedded = True
            crawl_data.embedded_at = datetime.utcnow()
            crawl_data.embedding_chunk_count = chunk_count

            await db.commit()
            await db.refresh(crawl_data)

            # Update task status
            await task_manager.update_status(task_id, TaskStatus.COMPLETED)
            await task_manager.set_result(task_id, data_id)

            # Send completion message
            await task_manager.send_progress(
                task_id,
                ProgressMessage(
                    type="complete",
                    message="Embedding completed successfully",
                    data={
                        "data_id": data_id,
                        "chunks_embedded": chunk_count,
                        "embedding_dimension": len(embeddings_list[0]) if embeddings_list else 0,
                        "collection_count": vector_store_service.get_collection_count()
                    }
                )
            )

        except asyncio.CancelledError:
            # Task was cancelled
            await task_manager.update_status(task_id, TaskStatus.CANCELLED)
            await task_manager.send_progress(
                task_id,
                ProgressMessage(type="error", message="Embedding cancelled by user")
            )
            raise  # Re-raise for proper cleanup

        except Exception as e:
            # Handle errors
            error_msg = str(e)
            await task_manager.set_error(task_id, error_msg)
            await task_manager.update_status(task_id, TaskStatus.FAILED)
            await task_manager.send_progress(
                task_id,
                ProgressMessage(type="error", message=f"Embedding failed: {error_msg}")
            )

    async def _check_cancelled(self, task_id: str) -> bool:
        """
        Check if task has been cancelled.

        Args:
            task_id: Task UUID

        Returns:
            True if cancelled, False otherwise
        """
        task_info = await task_manager.get_task(task_id)
        return task_info and task_info.status == TaskStatus.CANCELLED

    async def close(self):
        """Close HTTP client."""
        await self.client.aclose()


# Global service instance
embedding_service = EmbeddingService()
