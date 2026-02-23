# AIRA — AI-Powered Clinical Decision Support

**AIRA** (AI Research Assistant) provides evidence-based clinical answers powered by MedGemma and a RAG pipeline grounded in peer-reviewed open-access medical literature.

## Architecture

```
Next.js Frontend → FastAPI Backend → LangGraph RAG Agent → vLLM (MedGemma)
                                   ↘ ChromaDB (embeddings)
                                   ↘ Celery + Redis (async crawling)
```

---

## Quick Start

### 1. Clone & Configure

```bash
git clone https://github.com/Buddhilive/aira.git
cd aira
cp .env.example .env
# Edit .env with your HF_TOKEN (see below)
```

### 2. Start with Docker Compose

```bash
docker compose up -d
```

This starts: **Next.js** (`:3030`), **FastAPI** (`:8080`), **vLLM/MedGemma** (`:8080` internal), **ChromaDB**, **Redis**, **Celery worker**.

### 3. Verify MedGemma

```bash
python scripts/test_medgemma.py
```

---

## 🔑 Hugging Face Access Setup

MedGemma is a **gated model** — you need to request access before downloading.

### Step 1: Request Model Access

1. Go to [google/medgemma-27b-it](https://huggingface.co/google/medgemma-27b-it) on Hugging Face
2. Click **"Request access"** and fill out the form
3. Wait for approval (usually automatic, may take a few hours)

> **Alternative (lower VRAM):** Request access to [google/medgemma-4b-it](https://huggingface.co/google/medgemma-4b-it) for the 4B variant.

### Step 2: Create a Hugging Face Token

1. Go to [huggingface.co/settings/tokens](https://huggingface.co/settings/tokens)
2. Click **"New token"** → select **"Read"** access
3. Copy the token (starts with `hf_`)

### Step 3: Set `HF_TOKEN`

Add your token to `.env`:

```bash
HF_TOKEN=hf_your_token_here
```

Or export it directly:

```bash
export HF_TOKEN=hf_your_token_here
```

---

## 🖥️ GPU Requirements

### MedGemma 27B (default — `google/medgemma-27b-it`)

| Setup | GPU | VRAM | Notes |
|-------|-----|------|-------|
| **Recommended** | 1× A100 | 80 GB | Best single-GPU option |
| **Alternative** | 2× A6000 | 2× 48 GB | Multi-GPU with tensor parallelism |
| **Cloud** | 1× H100 | 80 GB | Fastest inference |

### MedGemma 4B (lightweight — `google/medgemma-4b-it`)

| Setup | GPU | VRAM | Notes |
|-------|-----|------|-------|
| **Recommended** | 1× A10G | 24 GB | Cost-effective cloud GPU |
| **Consumer** | 1× RTX 4090 | 24 GB | Works for development |
| **Minimum** | 1× RTX 3090 | 24 GB | Tight fit, reduce context |
| **Budget** | Any NVIDIA GPU | 12+ GB | Use `--max-model-len 2048` |

### Switching to MedGemma 4B

If you lack the VRAM for 27B, switch to 4B by updating `.env`:

```bash
MEDGEMMA_MODEL=google/medgemma-4b-it
```

And update the vLLM command in `docker-compose.yml`:

```yaml
command: >
  --model google/medgemma-4b-it
  --served-model-name medgemma-4b
  --host 0.0.0.0
  --port 8080
  --max-model-len 8192
  --gpu-memory-utilization 0.90
  --disable-log-requests
  --trust-remote-code
```

### Non-Docker Start (for development)

```bash
# Set HF_TOKEN first, then:
bash scripts/start_vllm.sh
```

---

## ☁️ Vertex AI (No GPU Required)

For teams without GPU access, AIRA supports MedGemma via **Vertex AI Model Garden**.

### Setup

1. Deploy MedGemma on [Vertex AI Model Garden](https://console.cloud.google.com/vertex-ai/model-garden)
2. Note the **Endpoint ID**
3. Configure `.env`:

```bash
USE_VERTEX=true
GCP_PROJECT_ID=your-project-id
GCP_LOCATION=us-central1
VERTEX_ENDPOINT_ID=your-endpoint-id
```

4. Authenticate:

```bash
gcloud auth application-default login
```

The Vertex AI service (`vertex_medgemma.py`) is a drop-in replacement with the same interface — no code changes needed.

---

## Environment Variables Reference

| Variable | Default | Description |
|----------|---------|-------------|
| `HF_TOKEN` | — | Hugging Face access token (required) |
| `MEDGEMMA_MODEL` | `medgemma-27b` | Served model name |
| `MEDGEMMA_BASE_URL` | `http://localhost:8080/v1` | vLLM API endpoint |
| `CHROMA_COLLECTION` | `medical_journals` | ChromaDB collection name |
| `EMBEDDING_MODEL` | `allenai/specter2` | Embedding model for RAG |
| `USE_VERTEX` | `false` | Use Vertex AI instead of local vLLM |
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
uv run uvicorn main:app --reload --port 8080
```

## License

This project is for research and educational purposes only. MedGemma is subject to Google's model license terms.
