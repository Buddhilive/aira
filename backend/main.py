"""
AIRA Backend - FastAPI application entry point.

Run with: uv run uvicorn main:app --reload --port 8080
"""

from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from config import settings
from routers import chat, health, ingest


@asynccontextmanager
async def lifespan(app: FastAPI):
    # ── Startup ──────────────────────────────────────────────────────
    from services.embedder import get_embedding_function

    get_embedding_function()
    print(f"[AIRA] Embedding model '{settings.embedding_model}' loaded.")
    print(f"[AIRA] ChromaDB persist dir: {settings.chroma_persist_dir}")
    print(f"[AIRA] MedGemma endpoint: {settings.medgemma_base_url}")

    yield

    # ── Shutdown ─────────────────────────────────────────────────────
    print("[AIRA] Shutting down.")


app = FastAPI(
    title="AIRA Backend",
    description="AI-powered Research Assistant for medical literature",
    version="0.1.0",
    lifespan=lifespan,
)

# ── CORS ─────────────────────────────────────────────────────────────
app.add_middleware(
    CORSMiddleware,
    allow_origins=[
        settings.frontend_url,
        "http://localhost:3000",
    ],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# ── Routers ──────────────────────────────────────────────────────────
app.include_router(health.router, tags=["Health"])
app.include_router(chat.router, tags=["Chat"])
app.include_router(ingest.router, tags=["Ingest"])


@app.get("/")
async def root():
    return {"message": "Welcome to AIRA Backend API"}
