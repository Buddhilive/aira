# AIRA Edge-Device Refactoring Plan

## Context
Refactoring the AIRA backend from a Docker/cloud-oriented architecture (vLLM + Redis/Celery + external services) to a lightweight edge-friendly architecture that runs entirely as a single process. The three key changes:
1. **vLLM → llama-cpp-python** — Local GGUF model inference, no GPU server needed
2. **Redis/Celery → SQLite** — Background job queue using aiosqlite, no external services
3. **Remove Docker** — Delete all Docker files; run directly on host

**ChromaDB stays as-is** (PersistentClient with local disk storage — already lightweight).

---

## Files Modified (6)

### 1. [backend/config.py](backend/config.py) — Replace vLLM/Redis settings with llama-cpp/SQLite settings

**Remove:**
- `medgemma_base_url`, `medgemma_api_key`, `medgemma_model` (vLLM)
- `redis_url`, `celery_broker_url`, `celery_result_backend` (Redis/Celery)

**Add:**
- `model_path: str = "./models/medgemma-1.5-4b-it-Q3_K_S.gguf"` — GGUF file path
- `n_ctx: int = 4096` — context window size
- `n_gpu_layers: int = 0` — 0=CPU only, increase for GPU offload
- `n_threads: int = 4` — CPU threads for inference
- `model_name: str = "medgemma-1.5-4b-it"` — display name for /v1/models
- `jobs_db_path: str = "./data/jobs.db"` — SQLite job queue database

**Keep unchanged:** `chroma_persist_dir`, `chroma_collection`, `embedding_model`, `hf_token`, `ncbi_api_key`, `frontend_url`, `log_level`, all Vertex AI settings

### 2. [backend/services/medgemma.py](backend/services/medgemma.py) — Complete rewrite: vLLM → llama-cpp-python

**Public API stays identical** (so [rag_graph.py](backend/agents/rag_graph.py) and [chat.py](backend/routers/chat.py) need ZERO changes):
- `MEDICAL_SYSTEM_PROMPT` — same constant
- `chat_completion(messages, temperature, max_tokens) -> str` — non-streaming
- `chat_completion_stream(messages, temperature, max_tokens) -> AsyncGenerator[str, None]` — streaming
- `async_stream_chat(messages, system) -> AsyncGenerator[str, None]` — system prompt wrapper
- `check_vllm_health() -> bool` — returns True if model loaded
- `get_model_info() -> dict` — returns local model metadata
- `wait_for_vllm(max_attempts, delay) -> None` — attempts to load model

**Implementation:**
- Singleton `llama_cpp.Llama` instance loaded at startup via `get_model()`
- `create_chat_completion(stream=False)` wrapped with `asyncio.to_thread()` (CPU-bound, must not block event loop)
- Streaming uses queue-based bridge: sync generator runs in `loop.run_in_executor()`, pushes tokens to `asyncio.Queue`, async generator reads from queue
- Remove all retry/backoff logic (no network — model is in-process)
- Remove `httpx` import (no HTTP health checks to vLLM)

### 3. [backend/routers/health.py](backend/routers/health.py) — Replace Redis/vLLM checks with SQLite/LLM checks

**Remove:** Redis ping check (`aioredis`), vLLM HTTP GET `/models` check
**Replace with:**
- `llm` — check if GGUF model is loaded via `check_vllm_health()` from medgemma
- `job_queue` — verify SQLite connectivity via `aiosqlite.connect()` + `SELECT 1`
- `chromadb` — keep existing PersistentClient heartbeat check (unchanged)

### 4. [backend/routers/ingest.py](backend/routers/ingest.py) — Replace Celery with SQLite job queue

**Replace all `tasks.crawl_tasks` imports** with `services.job_queue`:
- `POST /ingest/all` → `create_job("full_crawl")` returns job_id
- `POST /ingest/{journal_key}` → `create_job("journal_crawl", {"source_key": journal_key})` returns job_id
- `GET /ingest/status/{job_id}` → `get_job(job_id)` reads from SQLite
- `GET /ingest/stats` → unchanged (already reads from ChromaDB directly)

Error messages change from "Is Redis running?" to generic "Job queue error".

### 5. [backend/main.py](backend/main.py) — Update lifespan for edge architecture

**Lifespan startup changes:**
1. Embedding model load — unchanged
2. ChromaDB heartbeat — unchanged
3. **Replace** vLLM HTTP check with `get_model()` from medgemma (loads GGUF into memory)
4. **Add** `start_worker()` from `services.job_queue` (initializes SQLite + starts asyncio background task)

**Lifespan shutdown:**
- **Add** `stop_worker()` to cancel background job task

**Remove:** `httpx` import, vLLM `/models` HTTP check block

### 6. [backend/pyproject.toml](backend/pyproject.toml) — Update dependencies

**Remove:**
- `celery[redis]>=5.6.2`
- `openai>=2.21.0`
- `redis>=6.4.0`

**Add:**
- `llama-cpp-python>=0.3.0`
- `aiosqlite>=0.20.0`

---

## Files Created (1)

### [backend/services/job_queue.py](backend/services/job_queue.py) — NEW: SQLite-based async job queue

Replaces the entire `tasks/crawl_tasks.py` Celery module.

**Schema:**
```sql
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
```

**Public API:**
- `init_db()` — creates table if not exists
- `create_job(job_type, params) -> str` — insert pending job, return UUID
- `get_job(job_id) -> dict | None` — fetch job status/result
- `start_worker()` — init DB + launch `asyncio.create_task(_worker_loop())`
- `stop_worker()` — cancel the background task

**Worker loop:** Polls SQLite every 2 seconds for pending jobs. Processes one at a time:
- `full_crawl` → `crawl_all_journals()` + `embed_and_store()` per journal (logic lifted from `crawl_tasks.py`)
- `journal_crawl` → `crawl_journal(source_key)` + `embed_and_store()`
- Updates job status to `completed`/`failed` with result/error

---

## Files Deleted (5)

- [docker-compose.yml](docker-compose.yml)
- [Dockerfile](Dockerfile)
- [backend/Dockerfile](backend/Dockerfile)
- [.dockerignore](.dockerignore)
- [backend/tasks/crawl_tasks.py](backend/tasks/crawl_tasks.py) — replaced by `services/job_queue.py`

Also empty/delete `backend/tasks/__init__.py` (directory no longer needed).

---

## Files Updated (2 — documentation/config only)

### [.env.example](.env.example) — Rewrite for edge deployment
Remove all vLLM/Redis/Docker references. Add `MODEL_PATH`, `N_CTX`, `N_GPU_LAYERS`, `N_THREADS`, `MODEL_NAME`, `JOBS_DB_PATH`.

### [CLAUDE.md](CLAUDE.md) — Update stack description
- `Backend → FastAPI + LangGraph + Crawl4AI + ChromaDB + llama-cpp-python (GGUF)`
- `LLM → MedGemma 1.5 4B (GGUF Q3_K_S) via llama-cpp-python (local CPU/GPU)`
- Remove references to vLLM, Redis, Celery, Docker

---

## Files Unchanged (6) — verified no modifications needed

- [backend/agents/rag_graph.py](backend/agents/rag_graph.py) — imports `chat_completion`, `async_stream_chat` from medgemma (interface preserved)
- [backend/routers/chat.py](backend/routers/chat.py) — imports `run_rag_pipeline`, `stream_rag_response` from rag_graph (no direct vLLM/Redis dep)
- [backend/services/embedder.py](backend/services/embedder.py) — already uses PersistentClient, stays as-is
- [backend/services/retriever.py](backend/services/retriever.py) — uses `get_collection()` from embedder, unchanged
- [backend/services/crawler.py](backend/services/crawler.py) — pure Crawl4AI logic, no LLM/Redis dependency
- Frontend code — no changes (proxies to same backend `/v1/chat/completions`)

---

## Execution Order

1. **config.py** — foundation; all files import settings
2. **medgemma.py** — rewrite; rag_graph.py depends on its interface
3. **services/job_queue.py** — new file; ingest.py will depend on it
4. **routers/ingest.py** — swap Celery → job_queue calls
5. **routers/health.py** — swap Redis/vLLM checks → SQLite/LLM checks
6. **main.py** — wire lifespan (GGUF load, worker start/stop)
7. **pyproject.toml** — update deps, run `uv lock && uv sync`
8. **Delete** Docker files + crawl_tasks.py
9. **Update** .env.example + CLAUDE.md

## Verification

1. `cd backend && uv run python -c "from services.medgemma import get_model; get_model()"` — GGUF loads
2. `cd backend && uv run uvicorn main:app --reload --port 8888` — FastAPI starts, model loads, worker starts
3. `curl http://localhost:8888/health` — all services show connected/loaded
4. `curl -X POST http://localhost:8888/ingest/plos_medicine` — job queued, returns job_id
5. `curl http://localhost:8888/ingest/status/{job_id}` — shows running/completed
6. `curl -X POST http://localhost:8888/v1/chat/completions -H "Content-Type: application/json" -d '{"messages":[{"role":"user","content":"test"}]}'` — generates response via llama-cpp
