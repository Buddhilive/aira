import asyncio
import sys
from contextlib import asynccontextmanager
from fastapi import FastAPI

from db.database import init_db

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
    print("Shutdown complete")


app = FastAPI(title="Aira Backend", lifespan=lifespan)


@app.get("/")
async def root():
    return {"message": "Welcome to Aira Backend API"}


@app.get("/health")
async def health_check():
    return {"status": "ok"}
