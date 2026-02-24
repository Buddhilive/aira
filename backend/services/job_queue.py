"""
SQLite-based background job queue.

Replaces Redis + Celery with a simple SQLite table polled by an
asyncio background task running inside the FastAPI process.
"""

from __future__ import annotations

import asyncio
import json
import logging
import os
import uuid
from datetime import datetime, timezone

import aiosqlite

from config import settings

logger = logging.getLogger(__name__)

_worker_task: asyncio.Task | None = None


# ── Database helpers ───────────────────────────────────────────────────────


async def init_db() -> None:
    """Create the jobs table if it doesn't exist."""
    os.makedirs(os.path.dirname(settings.jobs_db_path) or ".", exist_ok=True)
    async with aiosqlite.connect(settings.jobs_db_path) as db:
        await db.execute("""
            CREATE TABLE IF NOT EXISTS jobs (
                id TEXT PRIMARY KEY,
                type TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'pending',
                params_json TEXT,
                result_json TEXT,
                error TEXT,
                created_at TEXT NOT NULL,
                started_at TEXT,
                completed_at TEXT
            )
        """)
        await db.commit()
    logger.info("Job queue database initialised: %s", settings.jobs_db_path)


async def create_job(job_type: str, params: dict | None = None) -> str:
    """Insert a new pending job and return its ID."""
    job_id = uuid.uuid4().hex
    now = datetime.now(timezone.utc).isoformat()
    async with aiosqlite.connect(settings.jobs_db_path) as db:
        await db.execute(
            "INSERT INTO jobs (id, type, status, params_json, created_at) "
            "VALUES (?, ?, 'pending', ?, ?)",
            (job_id, job_type, json.dumps(params or {}), now),
        )
        await db.commit()
    logger.info("Job created: id=%s type=%s", job_id, job_type)
    return job_id


async def get_job(job_id: str) -> dict | None:
    """Fetch a job by ID."""
    async with aiosqlite.connect(settings.jobs_db_path) as db:
        db.row_factory = aiosqlite.Row
        cursor = await db.execute("SELECT * FROM jobs WHERE id = ?", (job_id,))
        row = await cursor.fetchone()
        if row is None:
            return None
        return dict(row)


async def _update_job(job_id: str, **fields) -> None:
    """Update arbitrary fields on a job row."""
    set_clause = ", ".join(f"{k} = ?" for k in fields)
    values = list(fields.values()) + [job_id]
    async with aiosqlite.connect(settings.jobs_db_path) as db:
        await db.execute(
            f"UPDATE jobs SET {set_clause} WHERE id = ?",  # noqa: S608
            values,
        )
        await db.commit()


# ── Job execution ──────────────────────────────────────────────────────────


async def _process_job(job: dict) -> None:
    """Execute a single job (crawl + embed)."""
    from services.crawler import JOURNAL_SOURCES, crawl_all_journals, crawl_journal
    from services.embedder import embed_and_store

    job_id = job["id"]
    job_type = job["type"]
    params = json.loads(job["params_json"] or "{}")

    now = datetime.now(timezone.utc).isoformat()
    await _update_job(job_id, status="running", started_at=now)

    try:
        if job_type == "full_crawl":
            all_docs = await crawl_all_journals()
            total_docs = 0
            total_chunks = 0
            journal_stats: dict[str, dict] = {}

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
                            "[Job %s] Embedding failed for %s: %s",
                            job_id, source_key, exc,
                        )
                journal_stats[source_key] = {
                    "documents_crawled": doc_count,
                    "chunks_embedded": chunk_count,
                }

            result = {
                "total_documents": total_docs,
                "total_chunks": total_chunks,
                "journal_stats": journal_stats,
            }

        elif job_type == "journal_crawl":
            source_key = params.get("source_key", "")
            if source_key not in JOURNAL_SOURCES:
                raise ValueError(f"Unknown journal source: {source_key}")
            documents = await crawl_journal(source_key)
            chunk_count = embed_and_store(documents) if documents else 0
            result = {
                "source_key": source_key,
                "documents_crawled": len(documents),
                "chunks_embedded": chunk_count,
            }

        else:
            raise ValueError(f"Unknown job type: {job_type}")

        completed_at = datetime.now(timezone.utc).isoformat()
        await _update_job(
            job_id,
            status="completed",
            result_json=json.dumps(result),
            completed_at=completed_at,
        )
        logger.info("[Job %s] Completed: %s", job_id, result)

    except Exception as exc:
        logger.error("[Job %s] Failed: %s", job_id, exc)
        completed_at = datetime.now(timezone.utc).isoformat()
        await _update_job(
            job_id,
            status="failed",
            error=str(exc),
            completed_at=completed_at,
        )


# ── Background worker ─────────────────────────────────────────────────────


async def _worker_loop() -> None:
    """Poll SQLite for pending jobs and execute them one at a time."""
    logger.info("Background job worker started")
    while True:
        try:
            async with aiosqlite.connect(settings.jobs_db_path) as db:
                db.row_factory = aiosqlite.Row
                cursor = await db.execute(
                    "SELECT * FROM jobs WHERE status = 'pending' "
                    "ORDER BY created_at ASC LIMIT 1"
                )
                row = await cursor.fetchone()

            if row:
                job = dict(row)
                logger.info(
                    "Processing job %s (type=%s)", job["id"], job["type"]
                )
                await _process_job(job)
            else:
                await asyncio.sleep(2.0)

        except asyncio.CancelledError:
            logger.info("Background job worker cancelled")
            break
        except Exception as exc:
            logger.error("Worker loop error: %s", exc)
            await asyncio.sleep(5.0)


async def start_worker() -> None:
    """Initialise the database and start the background worker."""
    global _worker_task
    await init_db()
    _worker_task = asyncio.create_task(_worker_loop())


async def stop_worker() -> None:
    """Cancel the background worker task."""
    global _worker_task
    if _worker_task and not _worker_task.done():
        _worker_task.cancel()
        try:
            await _worker_task
        except asyncio.CancelledError:
            pass
    _worker_task = None
