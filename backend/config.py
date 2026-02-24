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

    # Local LLM (llama-cpp-python GGUF)
    model_path: str = "./models/medgemma-1.5-4b-it-Q3_K_S.gguf"
    n_ctx: int = 4096
    n_gpu_layers: int = 0
    n_threads: int = 4
    model_name: str = "medgemma-1.5-4b-it"

    # ChromaDB
    chroma_persist_dir: str = "./chroma_data"
    chroma_collection: str = "medical_journals"

    # SQLite job queue (replaces Redis/Celery)
    jobs_db_path: str = "./data/jobs.db"

    # Embeddings
    embedding_model: str = "allenai/specter2_base"

    # HuggingFace
    hf_token: str = ""

    # NCBI E-utilities (optional — enables higher rate limits for PMC crawl)
    ncbi_api_key: str = ""

    # Vertex AI (alternative cloud provider — set use_vertex=true to activate)
    use_vertex: bool = False
    gcp_project_id: str = ""
    gcp_location: str = "us-central1"
    vertex_endpoint_id: str = ""

    # App
    frontend_url: str = "http://localhost:3030"
    log_level: str = "info"


settings = Settings()
