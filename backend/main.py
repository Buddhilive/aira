import asyncio
import sys
from contextlib import asynccontextmanager
from fastapi import FastAPI

from db.database import init_db
from api.crawler import router as crawler_router
from api.vector import router as vector_router
from services.task_manager import task_manager, TaskStatus
from services.embedding import embedding_service

# Set Windows event loop policy for subprocess support
if sys.platform == "win32":
    asyncio.set_event_loop_policy(asyncio.WindowsProactorEventLoopPolicy())


@asynccontextmanager
async def lifespan(app: FastAPI):
    """
    Application lifespan manager.

    Handles startup and shutdown events:
    - Startup: Initialize database tables
    - Shutdown: Cancel running crawl tasks
    """
    # Startup
    print("Initializing database...")
    await init_db()
    print("Database initialized successfully")

    yield

    # Shutdown
    print("Shutting down...")
    # Cancel all running tasks
    for task_id, task_info in task_manager._tasks.items():
        if task_info.status in [TaskStatus.PENDING, TaskStatus.RUNNING]:
            await task_manager.cancel_task(task_id)
    # Close embedding service HTTP client
    await embedding_service.close()
    print("Shutdown complete")


app = FastAPI(title="Aira Backend", lifespan=lifespan)

# Include routers
app.include_router(crawler_router)
app.include_router(vector_router)


@app.get("/")
async def root():
    return {"message": "Welcome to Aira Backend API"}


@app.get("/health")
async def health_check():
    return {"status": "ok"}
