"""
Centralized application settings loaded from environment variables and .env file.
"""

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    # vLLM / MedGemma
    medgemma_base_url: str = "http://localhost:8880/v1"
    medgemma_api_key: str = "EMPTY"
    medgemma_model: str = "google/medgemma-1.5-4b-it"

    # ChromaDB
    chroma_persist_dir: str = "./chroma_data"
    chroma_collection: str = "medical_journals"

    # Redis / Celery
    redis_url: str = "redis://localhost:6779"
    celery_broker_url: str = "redis://localhost:6779/0"
    celery_result_backend: str = "redis://localhost:6779/1"

    # Embeddings
    embedding_model: str = "allenai/specter2"

    # HuggingFace
    hf_token: str = ""

    # NCBI E-utilities (optional — enables higher rate limits for PMC crawl)
    ncbi_api_key: str = ""

    # Vertex AI (alternative to local vLLM — set use_vertex=true to activate)
    use_vertex: bool = False
    gcp_project_id: str = ""
    gcp_location: str = "us-central1"
    vertex_endpoint_id: str = ""

    # App
    frontend_url: str = "http://localhost:3030"
    log_level: str = "info"


settings = Settings()
