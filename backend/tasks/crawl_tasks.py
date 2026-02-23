"""
Celery tasks for background crawling and embedding.

Provides three task types:
- ``run_full_crawl_task``   — crawl all 10 journal sources → embed results
- ``run_journal_crawl_task``— crawl a single journal → embed results
- ``scheduled_daily_crawl`` — automatic daily run at 02:00 UTC

Start the worker::

    cd backend && celery -A tasks.crawl_tasks worker --loglevel=info --pool=solo

Start the scheduler::

    cd backend && celery -A tasks.crawl_tasks beat --loglevel=info
"""

from __future__ import annotations

import asyncio
import logging
from datetime import datetime, timezone

from celery import Celery
from celery.schedules import crontab

from config import settings

logger = logging.getLogger(__name__)

# ── Celery application ──────────────────────────────────────────────────────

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
    task_acks_late=True,
    worker_prefetch_multiplier=1,
    beat_schedule={
        "daily-journal-crawl": {
            "task": "tasks.crawl_tasks.scheduled_daily_crawl",
            "schedule": crontab(hour=2, minute=0),  # 02:00 UTC daily
        },
    },
)


# ── Async bridge ────────────────────────────────────────────────────────────


def _run_async(coro):
    """Run an async coroutine from a synchronous Celery task context."""
    loop = asyncio.new_event_loop()
    try:
        return loop.run_until_complete(coro)
    finally:
        loop.close()


# ── Tasks ───────────────────────────────────────────────────────────────────


@celery_app.task(
    bind=True,
    name="tasks.crawl_tasks.run_full_crawl_task",
    time_limit=7200,       # 2-hour hard limit
    soft_time_limit=6600,  # 1h50m soft limit
)
def run_full_crawl_task(self) -> dict:
    """
    Crawl ALL configured journal sources, then embed the results.

    This is the main end-to-end ingestion pipeline task.
    Returns a summary dict with per-journal stats.
    """
    from services.crawler import crawl_all_journals
    from services.embedder import embed_and_store

    task_id = self.request.id
    logger.info("[FullCrawl %s] Starting full journal crawl + embed", task_id)
    start = datetime.now(timezone.utc)

    # Phase 1: Crawl
    all_docs = _run_async(crawl_all_journals())

    journal_stats: dict[str, dict] = {}
    total_docs = 0
    total_chunks = 0

    # Phase 2: Embed per journal
    for source_key, documents in all_docs.items():
        doc_count = len(documents)
        total_docs += doc_count

        chunk_count = 0
        if documents:
            try:
                chunk_count = embed_and_store(documents)
                total_chunks += chunk_count
            except Exception as exc:
                logger.error(
                    "[FullCrawl %s] Embedding failed for %s: %s",
                    task_id,
                    source_key,
                    exc,
                )

        journal_stats[source_key] = {
            "documents_crawled": doc_count,
            "chunks_embedded": chunk_count,
        }

        logger.info(
            "[FullCrawl %s] %s: %d docs → %d chunks",
            task_id,
            source_key,
            doc_count,
            chunk_count,
        )

    elapsed = (datetime.now(timezone.utc) - start).total_seconds()

    output = {
        "task_id": task_id,
        "status": "completed",
        "timestamp": datetime.now(timezone.utc).isoformat(),
        "duration_seconds": round(elapsed, 1),
        "total_documents": total_docs,
        "total_chunks": total_chunks,
        "journal_stats": journal_stats,
    }

    logger.info(
        "[FullCrawl %s] Complete: %d docs, %d chunks in %.1fs",
        task_id,
        total_docs,
        total_chunks,
        elapsed,
    )
    return output


@celery_app.task(
    bind=True,
    name="tasks.crawl_tasks.run_journal_crawl_task",
    time_limit=3600,       # 1-hour hard limit
    soft_time_limit=3300,  # 55m soft limit
)
def run_journal_crawl_task(self, source_key: str) -> dict:
    """
    Crawl a single journal source and embed the results.

    Args:
        source_key: Key from JOURNAL_SOURCES (e.g. 'plos_medicine').
    """
    from services.crawler import JOURNAL_SOURCES, crawl_journal
    from services.embedder import embed_and_store

    task_id = self.request.id

    if source_key not in JOURNAL_SOURCES:
        error_msg = (
            f"Unknown journal source '{source_key}'. "
            f"Valid keys: {list(JOURNAL_SOURCES.keys())}"
        )
        logger.error("[JournalCrawl %s] %s", task_id, error_msg)
        return {
            "task_id": task_id,
            "status": "failed",
            "error": error_msg,
        }

    logger.info("[JournalCrawl %s] Starting crawl for '%s'", task_id, source_key)
    start = datetime.now(timezone.utc)

    # Phase 1: Crawl
    try:
        documents = _run_async(crawl_journal(source_key))
    except Exception as exc:
        logger.error(
            "[JournalCrawl %s] Crawl failed for %s: %s",
            task_id,
            source_key,
            exc,
        )
        return {
            "task_id": task_id,
            "status": "failed",
            "source_key": source_key,
            "error": str(exc),
        }

    # Phase 2: Embed
    chunk_count = 0
    if documents:
        try:
            chunk_count = embed_and_store(documents)
        except Exception as exc:
            logger.error(
                "[JournalCrawl %s] Embedding failed for %s: %s",
                task_id,
                source_key,
                exc,
            )
            return {
                "task_id": task_id,
                "status": "partial",
                "source_key": source_key,
                "documents_crawled": len(documents),
                "chunks_embedded": 0,
                "error": f"Embedding failed: {exc}",
            }

    elapsed = (datetime.now(timezone.utc) - start).total_seconds()

    output = {
        "task_id": task_id,
        "status": "completed",
        "source_key": source_key,
        "timestamp": datetime.now(timezone.utc).isoformat(),
        "duration_seconds": round(elapsed, 1),
        "documents_crawled": len(documents),
        "chunks_embedded": chunk_count,
    }

    logger.info(
        "[JournalCrawl %s] Complete: %s → %d docs, %d chunks in %.1fs",
        task_id,
        source_key,
        len(documents),
        chunk_count,
        elapsed,
    )
    return output


@celery_app.task(name="tasks.crawl_tasks.scheduled_daily_crawl")
def scheduled_daily_crawl() -> dict:
    """
    Scheduled task: runs daily at 02:00 UTC via Celery Beat.

    Delegates to run_full_crawl_task synchronously so the beat
    schedule tracks completion correctly.
    """
    logger.info("[ScheduledCrawl] Triggering daily full crawl at %s", datetime.now(timezone.utc).isoformat())

    try:
        result = run_full_crawl_task.apply()
        return result.result if result.result else {"status": "no_result"}
    except Exception as exc:
        logger.error("[ScheduledCrawl] Daily crawl failed: %s", exc)
        return {
            "status": "failed",
            "timestamp": datetime.now(timezone.utc).isoformat(),
            "error": str(exc),
        }
