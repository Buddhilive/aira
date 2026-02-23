"""
Celery tasks for background crawling and embedding.

Start the worker with:
    cd backend && celery -A tasks.crawl_tasks worker --loglevel=info --pool=solo

Start the scheduler with:
    cd backend && celery -A tasks.crawl_tasks beat --loglevel=info
"""

from __future__ import annotations

import asyncio
import logging
from datetime import datetime

from celery import Celery
from celery.schedules import crontab

from config import settings

logger = logging.getLogger(__name__)

celery_app = Celery(
    "aira_tasks",
    broker=settings.celery_broker_url,
    backend=settings.celery_result_backend,
)

celery_app.conf.update(
    task_serializer="json",
    accept_content=["json"],
    result_serializer="json",
    timezone="UTC",
    enable_utc=True,
    task_track_started=True,
    beat_schedule={
        "weekly-journal-crawl": {
            "task": "tasks.crawl_tasks.scheduled_crawl_and_embed",
            "schedule": crontab(hour=2, minute=0, day_of_week=0),
        },
    },
)


def _run_async(coro):
    """Run an async coroutine from a sync Celery task."""
    loop = asyncio.new_event_loop()
    try:
        return loop.run_until_complete(coro)
    finally:
        loop.close()


@celery_app.task(bind=True, name="tasks.crawl_tasks.crawl_urls_task")
def crawl_urls_task(self, urls: list[str], max_pages: int = 10) -> dict:
    """Celery task: crawl the given URLs and return results."""
    from services.crawler import crawl_urls

    logger.info(f"[CrawlTask {self.request.id}] Starting crawl for {len(urls)} URLs")

    results = _run_async(crawl_urls(urls=urls, max_pages=max_pages))

    successful = [r for r in results if r.success]
    failed = [r for r in results if not r.success]

    output = {
        "task_id": self.request.id,
        "timestamp": datetime.utcnow().isoformat(),
        "total_urls": len(urls),
        "successful": len(successful),
        "failed": len(failed),
        "results": [
            {
                "url": r.url,
                "title": r.title,
                "content_length": len(r.content),
                "success": r.success,
                "error": r.error,
            }
            for r in results
        ],
        "_crawled_data": [
            {"content": r.content, "metadata": r.metadata}
            for r in successful
        ],
    }

    logger.info(
        f"[CrawlTask {self.request.id}] Completed: "
        f"{len(successful)} success, {len(failed)} failed"
    )
    return output


@celery_app.task(bind=True, name="tasks.crawl_tasks.embed_documents_task")
def embed_documents_task(self, task_id: str | None = None) -> dict:
    """Celery task: embed crawled documents into ChromaDB."""
    from services.embedder import embed_and_store

    logger.info(f"[EmbedTask {self.request.id}] Starting embedding")

    total_chunks = 0
    documents_processed = 0

    if task_id:
        crawl_result = celery_app.AsyncResult(task_id)
        if crawl_result.ready() and crawl_result.result:
            crawled_data = crawl_result.result.get("_crawled_data", [])
            for item in crawled_data:
                content = item.get("content", "")
                metadata = item.get("metadata", {})
                if content:
                    chunks = embed_and_store(text=content, metadata=metadata)
                    total_chunks += chunks
                    documents_processed += 1
    else:
        logger.warning(
            f"[EmbedTask {self.request.id}] No task_id provided, nothing to embed"
        )

    output = {
        "task_id": self.request.id,
        "source_crawl_task": task_id,
        "timestamp": datetime.utcnow().isoformat(),
        "documents_processed": documents_processed,
        "total_chunks_stored": total_chunks,
    }

    logger.info(
        f"[EmbedTask {self.request.id}] Done: "
        f"{documents_processed} docs, {total_chunks} chunks"
    )
    return output


@celery_app.task(name="tasks.crawl_tasks.scheduled_crawl_and_embed")
def scheduled_crawl_and_embed() -> dict:
    """Periodic task: crawl all default journal URLs and embed the results."""
    from services.crawler import DEFAULT_JOURNAL_URLS, crawl_urls
    from services.embedder import embed_and_store

    logger.info("[ScheduledCrawl] Starting weekly journal crawl")

    results = _run_async(crawl_urls(urls=DEFAULT_JOURNAL_URLS))

    successful = [r for r in results if r.success]
    total_chunks = 0

    for result in successful:
        chunks = embed_and_store(text=result.content, metadata=result.metadata)
        total_chunks += chunks

    output = {
        "timestamp": datetime.utcnow().isoformat(),
        "urls_crawled": len(DEFAULT_JOURNAL_URLS),
        "successful": len(successful),
        "failed": len(results) - len(successful),
        "total_chunks_stored": total_chunks,
    }

    logger.info(f"[ScheduledCrawl] Done: {output}")
    return output
