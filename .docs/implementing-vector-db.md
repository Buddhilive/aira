# Vector DB Service Implementation Plan

## Goal Description
Implement an API service in FastAPI to generate embeddings for previously stored crawled data (SQLite), store them in a persistent ChromaDB instance, and provide user feedback via SSE streaming. The service uses a local LM Studio API with the `mradermacher/Qwen3-Embedding-Medical-0.6B-GGUF` model for embedding generation.

## Proposed Changes

### Dependencies
- Add `chromadb`, `httpx`, and `langchain-text-splitters` to the project using `uv add` in `backend`.

### Vector Store Service
#### [NEW] `backend/services/vector_store.py`
- Setup ChromaDB client using `chromadb.PersistentClient(path="./chroma_db")`.
- Create or get a collection named `crawled_data`.
- Provide helper methods: `add_embeddings`, `delete_embeddings_by_data_id`.

### Embedding & Processing Service
#### [NEW] `backend/services/embedding.py`
- Async REST client (using `httpx`) pointing to `http://localhost:1234/v1/embeddings`.
- Implementation to chunk markdown using `RecursiveCharacterTextSplitter`.
- Loop through chunks, fetch embeddings from LM Studio API (`mradermacher/Qwen3-Embedding-Medical-0.6B-GGUF`), and persist to ChromaDB.
- Integrate with `task_manager` to send progress updates (SSE), including error handling if LM Studio is unreachable.
- Check task cancelation frequently and abort cleanly if requested.

### API Endpoints
#### [NEW] `backend/api/vector.py`
- `POST /api/vector/embed/{data_id}` - Start background task. Returns `task_id`.
- `GET /api/vector/stream/{task_id}` - Stream progress using SSE (reusing `task_manager` pattern).
- `DELETE /api/vector/tasks/{task_id}` - Cancel background task.
- `DELETE /api/vector/data/{data_id}` - Delete embedded data from ChromaDB.

### Application Entrypoint
#### [MODIFY] `backend/main.py`
- Include `vector.router`.

## Verification Plan

### Automated Tests
- Swagger UI will be used for testing at `http://localhost:8000/docs`.

### Manual Verification
1. Run backend server (`cd backend && uv run uvicorn main:app --reload`).
2. Have LM Studio running locally serving `mradermacher/Qwen3-Embedding-Medical-0.6B-GGUF` on port 1234.
3. Access Swagger UI (`/docs`).
4. Trigger a crawl to get some `CrawlData` (if database is empty), wait until completed.
5. Hit `POST /api/vector/embed/{data_id}`.
6. Connect to `GET /api/vector/stream/{task_id}` in browser to watch SSE progress.
7. Test `/api/vector/tasks/{task_id}` deletion while running to verify abortion.
8. Test `DELETE /api/vector/data/{data_id}` to verify ChromaDB deletion.
