import asyncio
import sys
from contextlib import asynccontextmanager
from fastapi import FastAPI

from db.database import init_db
from api.chroma import router as chroma_router
from services.chroma_manager import chroma_manager
from services.task_manager import task_manager, TaskStatus

# Set Windows event loop policy for subprocess support
if sys.platform == "win32":
    asyncio.set_event_loop_policy(asyncio.WindowsProactorEventLoopPolicy())


@asynccontextmanager
async def lifespan(app: FastAPI):
    """
    Application lifespan manager.

    Handles startup and shutdown events:
    - Startup: Initialize database tables and ChromaDB client
    - Shutdown: Cancel running tasks and release ChromaDB locks
    """
    # Startup
    print("Initializing database...")
    await init_db()
    print("Database initialized successfully")

    print("Initializing ChromaDB...")
    chroma_manager.client  # triggers lazy init
    print("ChromaDB initialized successfully")

    yield

    # Shutdown
    print("Shutting down...")
    for task_id, task_info in task_manager._tasks.items():
        if task_info.status in (TaskStatus.PENDING, TaskStatus.RUNNING):
            await task_manager.cancel_task(task_id)
    chroma_manager.shutdown()
    print("Shutdown complete")


app = FastAPI(title="Aira Backend", lifespan=lifespan)

app.include_router(chroma_router)


@app.get("/")
async def root():
    return {"message": "Welcome to Aira Backend API"}


@app.get("/health")
async def health_check():
    return {"status": "ok"}
