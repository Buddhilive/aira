"""
AIRA Backend — FastAPI application entry point.

Run with: uv run uvicorn main:app --reload --port 8888
"""

from __future__ import annotations

import logging
import time
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from starlette.middleware.base import BaseHTTPMiddleware

from config import settings
from routers import chat, health, ingest

# ── Logging configuration ───────────────────────────────────────────────────

logging.basicConfig(
    level=getattr(logging, settings.log_level.upper(), logging.INFO),
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
    datefmt="%Y-%m-%d %H:%M:%S",
)
logger = logging.getLogger("aira")


# ── Request logging middleware ──────────────────────────────────────────────


class RequestLoggingMiddleware(BaseHTTPMiddleware):
    """Log every request with method, path, status code, and duration."""

    async def dispatch(self, request: Request, call_next):
        start = time.perf_counter()
        response = await call_next(request)
        duration_ms = (time.perf_counter() - start) * 1000

        logger.info(
            "%s %s → %d (%.1fms)",
            request.method,
            request.url.path,
            response.status_code,
            duration_ms,
        )
        return response


# ── Startup / Shutdown lifecycle ────────────────────────────────────────────


@asynccontextmanager
async def lifespan(app: FastAPI):
    # ── Startup ──────────────────────────────────────────────────────
    logger.info("=" * 60)
    logger.info("AIRA Backend starting up...")
    logger.info("=" * 60)

    # 1. Load embedding model
    from services.embedder import get_embedding_function

    get_embedding_function()
    logger.info("✓ Embedding model '%s' loaded", settings.embedding_model)

    # 2. Verify ChromaDB connection
    try:
        from services.embedder import get_chroma_client

        client = get_chroma_client()
        client.heartbeat()
        logger.info("✓ ChromaDB connection verified (path=%s)", settings.chroma_persist_dir)
    except Exception as exc:
        logger.warning("✗ ChromaDB connection failed: %s", exc)
        logger.warning("  The app will start but RAG retrieval may fail.")

    # 3. Load GGUF model
    try:
        from services.medgemma import get_model

        get_model()
        logger.info("✓ GGUF model loaded: %s", settings.model_path)
    except Exception as exc:
        logger.warning("✗ GGUF model load failed: %s", exc)
        logger.warning("  The app will start but LLM generation will fail.")

    # 4. Initialise SQLite job queue + background worker
    from services.job_queue import start_worker

    await start_worker()
    logger.info("✓ Background job worker started")

    logger.info("─" * 60)
    logger.info("AIRA Backend ready at http://0.0.0.0:8888")
    logger.info("  Frontend URL: %s", settings.frontend_url)
    logger.info("  Model:        %s", settings.model_path)
    logger.info("  ChromaDB:     %s", settings.chroma_persist_dir)
    logger.info("─" * 60)

    yield

    # ── Shutdown ─────────────────────────────────────────────────────
    from services.job_queue import stop_worker

    await stop_worker()
    logger.info("AIRA Backend shutting down.")


# ── FastAPI app ─────────────────────────────────────────────────────────────

app = FastAPI(
    title="AIRA Backend",
    description="AI-powered Research Assistant for medical literature",
    version="0.1.0",
    lifespan=lifespan,
)

# ── Middleware ───────────────────────────────────────────────────────────────

app.add_middleware(RequestLoggingMiddleware)

app.add_middleware(
    CORSMiddleware,
    allow_origins=[
        settings.frontend_url,
        "http://localhost:3000",
        "http://localhost:3030",
    ],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
    expose_headers=["X-Evidence-Sources"],
)

# ── Routers ──────────────────────────────────────────────────────────────────

app.include_router(health.router, tags=["Health"])
app.include_router(chat.router, tags=["Chat"])
app.include_router(ingest.router, tags=["Ingest"])


@app.get("/")
async def root():
    return {
        "message": "Welcome to AIRA Backend API",
        "docs": "/docs",
        "health": "/health",
        "models": "/v1/models",
    }
