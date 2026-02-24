# AIRA (Artificial Intelligence Research Agent)

AIRA is an Open Source AI powered search engine for Medical Research.

## Backend Development

### Project Structure

```text
backend/
├── api/
│   ├── __init__.py
│   ├── crawler.py       # Crawler REST endpoints
│   └── vector.py        # Vector DB REST endpoints
├── db/
│   ├── __init__.py
│   ├── database.py      # Async SQLAlchemy setup
│   └── models.py        # Database models (CrawlData)
├── services/
│   ├── __init__.py
│   ├── crawler.py       # Crawl4AI integration service
│   ├── embedding.py     # Embedding generation service (LM Studio)
│   ├── task_manager.py  # Async task tracking & SSE messaging
│   └── vector_store.py  # ChromaDB client wrapper
├── main.py              # FastAPI application entrypoint
├── dev.db               # SQLite database (auto-created)
└── pyproject.toml       # Python dependencies (uv)
```

### API Documentation

#### Crawler Endpoints
- `POST /api/crawl`: Start a background crawl task for a given URL. Returns `task_id`.
- `GET /api/crawl/{task_id}/stream`: Subscribe to Server-Sent Events (SSE) for crawl progress updates.
- `DELETE /api/crawl/{task_id}`: Cancel a running crawl task.
- `GET /api/data`: Retrieve a list of all crawled data entries.
- `DELETE /api/data/{id}`: Delete a specific crawled data entry from the database.

#### Vector Database Endpoints
- `POST /api/vector/embed/{data_id}`: Start a background task to generate embeddings for a specific data entry. Returns `task_id`.
- `GET /api/vector/stream/{task_id}`: Subscribe to SSE for embedding generation progress.
- `DELETE /api/vector/tasks/{task_id}`: Cancel a running embedding task.
- `DELETE /api/vector/data/{data_id}`: Delete embeddings associated with a specific data ID from ChromaDB.
