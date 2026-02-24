"""
Async SQLAlchemy database configuration for Aira backend.

Uses SQLite with aiosqlite driver for async operations.
"""

from typing import AsyncGenerator
from sqlalchemy.ext.asyncio import (
    create_async_engine,
    AsyncSession,
    async_sessionmaker,
)
from sqlalchemy.orm import declarative_base
from sqlalchemy.pool import NullPool

# Database URL (SQLite with aiosqlite)
DATABASE_URL = "sqlite+aiosqlite:///./dev.db"

# Create async engine
# NullPool for SQLite (no connection pooling needed)
engine = create_async_engine(
    DATABASE_URL,
    poolclass=NullPool,  # SQLite doesn't benefit from connection pooling
    echo=False,  # Set to True for SQL debug logging
)

# Async session factory
AsyncSessionLocal = async_sessionmaker(
    engine,
    class_=AsyncSession,
    expire_on_commit=False,  # Keep objects usable after commit
    autocommit=False,
    autoflush=False,
)

# Declarative base for ORM models
Base = declarative_base()


# Dependency for FastAPI route handlers
async def get_db() -> AsyncGenerator[AsyncSession, None]:
    """
    Async context manager for database sessions.

    Usage in FastAPI:
        @router.get("/endpoint")
        async def endpoint(db: AsyncSession = Depends(get_db)):
            # Use db session here
    """
    async with AsyncSessionLocal() as session:
        try:
            yield session
            await session.commit()
        except Exception:
            await session.rollback()
            raise
        finally:
            await session.close()


# Initialize database (create tables)
async def init_db():
    """
    Create all tables defined in models.
    Call this on application startup.
    """
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
