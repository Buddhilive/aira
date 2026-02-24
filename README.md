# AIRA: AI-powered Research Assistant

AIRA is a Clinical Decision Support System (CDSS) designed for medical professionals and researchers. Like OpenEvidence, it provides evidence-based answers to medical queries by indexing and searching the latest high-impact medical journals.

## 🏛 Architecture

```text
User Query → Next.js (Frontend) → FastAPI (Backend) → LangGraph Agent:
  (1) Query Analysis: Determine intent and key medical entities.
  (2) ChromaDB Hybrid Search: Vector (SPECTER2) + BM25 keyword search.
  (3) Cross-encoder Rerank: 精确度提升 for top candidates.
  (4) Context Assembly: Build context with proper citations.
  (5) MedGemma 1.5 4B: Clinical-tuned generation.
  (6) Safety Check: Validate against medical guidelines.
  → Streamed response (SSE) back to UI.
```

### Tech Stack

| Component | Technology |
| :--- | :--- |
| **Frontend** | Next.js 15, Tailwind CSS, shadcn/ui |
| **Backend** | FastAPI, LangGraph, Pydantic |
| **LLM** | MedGemma 1.5 4B (via vLLM) |
| **Vector DB** | ChromaDB (SPECTER2 Embeddings) |
| **Cache** | Redis |
| **Package Management** | pnpm (Node), uv (Python) |

### Journals Indexed
1. NEJM (New England Journal of Medicine)
2. The Lancet
3. JAMA (Journal of the American Medical Association)
4. BMJ (British Medical Journal)
5. Nature Medicine
6. Annals of Internal Medicine
7. Journal of Clinical Oncology
8. Circulation
9. Lancet Infectious Diseases
10. Lancet Oncology

## 📋 Prerequisites
- **Node.js**: 20.x or higher
- **Python**: 3.11+ (recommended using `uv`)
- **GPU**: NVIDIA GPU with at least 16GB VRAM (for MedGemma 4B)
- **Hugging Face**: Access approval for [google/medgemma-1.1-4b-it](https://huggingface.co/google/medgemma-1.1-4b-it)

## 🚀 Quick Start

1. **Clone the repository**
   ```bash
   git clone https://github.com/your-repo/aira.git
   cd aira
   ```

2. **Configure Environment**
   ```bash
   cp .env.example .env
   # Set HF_TOKEN with your Hugging Face token
   ```

3. **Spin up Infrastructure**
   ```bash
   docker compose up -d chromadb redis
   ```

4. **Install Dependencies**
   ```bash
   make setup
   ```

5. **Start Development Servers**
   ```bash
   make dev
   ```

## 📥 Initial Data Ingestion
After the services are up, trigger the first crawl to populate the vector database:

```bash
make crawl
```
**Expected Output:**
```json
{"status": "started", "task_id": "crawl_...", "message": "Crawler-ingest pipeline initiated for 10 journals"}
```

## 🛡 Medical Disclaimer

> [!IMPORTANT]
> **AIRA is for research and educational purposes only.** It is not intended for clinical use or to replace professional medical advice. Always consult with a qualified healthcare provider for medical diagnosis and treatment.

## 🤝 Contributing
Contributions are welcome! Please see [CONTRIBUTING.md](CONTRIBUTING.md) for guidelines.

## 📄 License
Apache License 2.0 (matching Google MedGemma's license).
