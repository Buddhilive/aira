"""
Database models for web crawling data storage.
"""

from sqlalchemy import Column, Integer, String, Text, DateTime, JSON, Boolean
from sqlalchemy.sql import func
from db.database import Base


class CrawlData(Base):
    """
    Stores crawled web page data.

    Columns:
        id: Primary key, auto-incrementing integer
        url: Source URL (up to 2048 characters), indexed
        markdown: Cleaned markdown content (nullable)
        html: Raw HTML content (nullable)
        metadata: JSON field for flexible data storage (nullable)
            - title: Page title
            - description: Meta description
            - links_count: Number of links found
            - images_count: Number of images found
            - status_code: HTTP status code
            - error_message: If crawl had issues
        created_at: Timestamp with timezone (auto-generated)
        is_embedded: Boolean flag indicating if embeddings have been generated
        embedded_at: Timestamp when embeddings were generated (nullable)
        embedding_chunk_count: Number of chunks embedded (nullable)
    """

    __tablename__ = "crawl_data"

    # Primary key
    id = Column(Integer, primary_key=True, index=True, autoincrement=True)

    # Source URL
    url = Column(String(2048), nullable=False, index=True)

    # Content fields
    markdown = Column(Text, nullable=True)  # Markdown content
    html = Column(Text, nullable=True)  # Raw HTML

    # Metadata (JSON field for flexibility)
    # Note: Using 'crawl_metadata' instead of 'metadata' (reserved by SQLAlchemy)
    crawl_metadata = Column(JSON, nullable=True)

    # Timestamps
    created_at = Column(
        DateTime(timezone=True), server_default=func.now(), nullable=False
    )

    # Embedding status tracking
    is_embedded = Column(Boolean, default=False, nullable=False, index=True)
    embedded_at = Column(DateTime(timezone=True), nullable=True)
    embedding_chunk_count = Column(Integer, nullable=True)

    def __repr__(self):
        return f"<CrawlData(id={self.id}, url={self.url[:50]})>"
