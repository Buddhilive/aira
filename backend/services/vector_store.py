"""
ChromaDB vector store service for managing embeddings.

Provides persistent storage for document embeddings with metadata.
"""

import chromadb
from chromadb.config import Settings
from typing import List, Dict, Any, Optional
import os


class VectorStoreService:
    """
    Service for managing ChromaDB vector storage.

    Maintains a persistent ChromaDB collection for crawled data embeddings.
    Supports adding, querying, and deleting embeddings with metadata.
    """

    def __init__(self, persist_directory: str = "./chroma_data"):
        """
        Initialize ChromaDB client with persistent storage.

        Args:
            persist_directory: Path for ChromaDB data storage
        """
        self.persist_directory = persist_directory

        # Create directory if it doesn't exist
        os.makedirs(persist_directory, exist_ok=True)

        # Initialize persistent client
        self.client = chromadb.PersistentClient(
            path=persist_directory,
            settings=Settings(
                anonymized_telemetry=False,
                allow_reset=False,
            )
        )

        # Collection name constant
        self.collection_name = "crawled_data"

    def get_or_create_collection(self):
        """
        Get or create the crawled_data collection.

        Returns:
            Collection object
        """
        return self.client.get_or_create_collection(
            name=self.collection_name,
            metadata={"description": "Embeddings for crawled web content"}
        )

    async def add_embeddings(
        self,
        embeddings: List[List[float]],
        documents: List[str],
        metadatas: List[Dict[str, Any]],
        ids: List[str]
    ):
        """
        Add embeddings to the collection.

        Args:
            embeddings: List of embedding vectors
            documents: List of text chunks
            metadatas: List of metadata dicts
            ids: List of document IDs
        """
        collection = self.get_or_create_collection()

        collection.add(
            embeddings=embeddings,
            documents=documents,
            metadatas=metadatas,
            ids=ids
        )

    async def delete_by_data_id(self, data_id: int) -> int:
        """
        Delete all embeddings for a specific CrawlData ID.

        Args:
            data_id: CrawlData table ID

        Returns:
            Number of embeddings deleted
        """
        collection = self.get_or_create_collection()

        # Query for all documents with this data_id
        results = collection.get(
            where={"data_id": data_id}
        )

        if not results or not results['ids']:
            return 0

        # Delete by IDs
        collection.delete(ids=results['ids'])

        return len(results['ids'])

    async def query(
        self,
        query_embeddings: List[List[float]],
        n_results: int = 10,
        where: Optional[Dict[str, Any]] = None
    ):
        """
        Query for similar embeddings.

        Args:
            query_embeddings: Query embedding vectors
            n_results: Number of results to return
            where: Optional metadata filters

        Returns:
            Query results with documents, distances, metadatas
        """
        collection = self.get_or_create_collection()

        return collection.query(
            query_embeddings=query_embeddings,
            n_results=n_results,
            where=where
        )

    def get_collection_count(self) -> int:
        """Get total number of embeddings in collection."""
        collection = self.get_or_create_collection()
        return collection.count()


# Global singleton instance
vector_store_service = VectorStoreService()
