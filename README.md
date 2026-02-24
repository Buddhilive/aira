# AIRA — AI-Powered Clinical Decision Support

**AIRA** (AI Research Assistant) provides evidence-based clinical answers powered by MedGemma and a RAG pipeline grounded in peer-reviewed open-access medical literature.

## Architecture

```
Next.js Frontend → FastAPI Backend → LangGraph RAG Agent → llama-cpp-python (GGUF)
                                   ↘ ChromaDB (embeddings, local disk)
                                   ↘ SQLite job queue (async crawling)
```

Designed for **edge devices** — runs entirely as a single process with no external services (no Docker, no Redis, no GPU server).

---

## Quick Start

### 1. Clone & Configure

```bash
git clone https://github.com/Buddhilive/aira.git
cd aira
cp .env.example .env
# Edit .env — set MODEL_PATH to your GGUF file location
```

### 2. Download a GGUF Model

Download a quantised MedGemma model (e.g. from [unsloth/medgemma-1.5-4b-it-GGUF](https://huggingface.co/unsloth/medgemma-1.5-4b-it-GGUF)):

```bash
mkdir -p backend/models
# Download the Q3_K_S variant (~2 GB)
huggingface-cli download unsloth/medgemma-1.5-4b-it-GGUF \
  medgemma-1.5-4b-it-Q3_K_S.gguf \
  --local-dir backend/models
```

### 3. Start the Backend

```bash
cd backend
uv sync
uv run uvicorn main:app --reload --port 8888
```

### 4. Start the Frontend

```bash
pnpm install
pnpm dev
```

Open [http://localhost:3030](http://localhost:3030).

### 5. Populate the Knowledge Base

Trigger a full crawl of all 10 medical journal sources:

```bash
curl -X POST http://localhost:8888/ingest/all
```

Monitor progress:

```bash
curl http://localhost:8888/ingest/status/{job_id}
```

---

## Hugging Face Access Setup

MedGemma is a **gated model** — you need to request access before downloading.

1. Go to [google/medgemma-4b-it](https://huggingface.co/google/medgemma-4b-it) on Hugging Face
2. Click **"Request access"** and fill out the form
3. Create a token at [huggingface.co/settings/tokens](https://huggingface.co/settings/tokens) with **Read** access
4. Add to `.env`: `HF_TOKEN=hf_your_token_here`

---

## Hardware Requirements

AIRA is optimised for edge devices using quantised GGUF models:

| Quantisation | RAM Required | Quality | Notes |
|-------------|-------------|---------|-------|
| **Q3_K_S** | ~2 GB | Good | Smallest, fastest |
| **Q4_K_M** | ~3 GB | Better | Recommended balance |
| **Q5_K_M** | ~4 GB | Best | Higher quality |

Additional memory: ~500 MB for embedding model (SPECTER2) + ChromaDB.

**Minimum:** 8 GB RAM total, any modern CPU.
**GPU offload (optional):** Set `N_GPU_LAYERS` in `.env` to offload layers to GPU.

---

## Vertex AI (Cloud Alternative)

For teams without local compute, AIRA supports MedGemma via **Vertex AI Model Garden**.

```bash
USE_VERTEX=true
GCP_PROJECT_ID=your-project-id
GCP_LOCATION=us-central1
VERTEX_ENDPOINT_ID=your-endpoint-id
```

Authenticate with `gcloud auth application-default login`.

---

## Environment Variables Reference

| Variable | Default | Description |
|----------|---------|-------------|
| `HF_TOKEN` | — | Hugging Face access token |
| `MODEL_PATH` | `./models/medgemma-1.5-4b-it-Q3_K_S.gguf` | Path to GGUF model file |
| `N_CTX` | `4096` | Context window size |
| `N_GPU_LAYERS` | `0` | GPU layers to offload (0 = CPU only) |
| `N_THREADS` | `4` | CPU threads for inference |
| `MODEL_NAME` | `medgemma-1.5-4b-it` | Display name for /v1/models |
| `CHROMA_PERSIST_DIR` | `./chroma_data` | ChromaDB storage directory |
| `CHROMA_COLLECTION` | `medical_journals` | ChromaDB collection name |
| `JOBS_DB_PATH` | `./data/jobs.db` | SQLite job queue database |
| `EMBEDDING_MODEL` | `allenai/specter2` | Embedding model for RAG |
| `USE_VERTEX` | `false` | Use Vertex AI instead of local GGUF |
| `GCP_PROJECT_ID` | — | Google Cloud project (Vertex AI only) |
| `VERTEX_ENDPOINT_ID` | — | Vertex AI endpoint (Vertex AI only) |

---

## Development

```bash
# Frontend (Next.js)
pnpm install
pnpm dev

# Backend (FastAPI)
cd backend
uv sync
uv run uvicorn main:app --reload --port 8888
```

## License

This project is for research and educational purposes only. MedGemma is subject to Google's model license terms.
