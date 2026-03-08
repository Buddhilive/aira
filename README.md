# AIRA (Artificial Intelligence Research Agent)

AIRA is a modern, open-source AI-powered research engine specifically designed for **Medical Research**. It leverages specialized medical LLMs and high-performance vector databases to provide secure, private, and evidence-based assistance to healthcare professionals and researchers.

## The Story of AIRA

AIRA stands for Artificial Intelligence Research Agent. It is a smart tool built to help doctors find the best medical information quickly.

But the name has a much deeper meaning. It is pronounced exactly like "Ira," which is the name of my mother. I added the letter "A" at the start to create a professional name while keeping the sound of her name at its heart.

I built this project to honor my mom. By naming it AIRA, I want to make sure her name is remembered.

## 🚀 Key Features

- **Evidence-Based Chat:** Conversational interface powered by **MedGemma**, featuring real-time RAG (Retrieval-Augmented Generation) against a PubMed-derived knowledge base.
- **Asymmetric Medical RAG:** Optimized retrieval using `Qwen3-Embedding-Medical-0.6B`, utilizing instruction-based query embedding for superior clinical relevance.
- **Advanced AI UI:** Built with `ai-elements`, providing sophisticated components for **Reasoning** (Chain-of-Thought), **Sources** (Citations), and **Speech Input**.
- **Evidence Management:** Direct control over the medical knowledge base. Upload, import, and manage specialized ChromaDB archives (`.tar.gz`) directly from the dashboard.
- **Offline Pipeline:** Includes a complete data pipeline (Jupyter/Python) to fetch, process, and embed PubMed abstracts for specialized research fields.
- **Real-time Monitoring:** SSE-based (Server-Sent Events) progress tracking for large-scale database imports and AI generations.

## 🛠️ Tech Stack

### Frontend
- **Framework:** [Next.js 16](https://nextjs.org/) (App Router, React 19)
- **AI Integration:** [Vercel AI SDK](https://sdk.vercel.ai/docs) (`ai` and `@ai-sdk/react`)
- **Styling:** [Tailwind CSS 4](https://tailwindcss.com/)
- **UI Components:** [Radix UI](https://www.radix-ui.com/), [Lucide React](https://lucide.dev/), and custom [ai-elements](https://github.com/your-repo/ai-elements).
- **Animations:** [Motion](https://motion.dev/)

### Backend
- **Framework:** [FastAPI](https://fastapi.tiangolo.com/) (Python 3.12+)
- **Vector Database:** [ChromaDB](https://www.trychroma.com/)
- **ORM:** [SQLAlchemy](https://www.sqlalchemy.org/) with [aiosqlite](https://github.com/omnilib/aiosqlite)
- **Task Management:** Custom async task manager with SSE streaming for background operations.

### AI Engine (Local)
- **Inference Server:** [LM Studio](https://lmstudio.ai/) (Expected at `http://localhost:1234/v1`)
- **Reasoning Model:** `medgemma-1.5-4b-it` (MedGemma-2 based)
- **Embedding Model:** `Qwen3-Embedding-Medical-0.6B-GGUF` (using `Instruct:` prefix for queries)

## 📂 Project Structure

```text
aira/
├── app/                  # Next.js App Router (Frontend)
│   ├── (private)/        # Protected routes (Chat, Evidence, Dashboard)
│   └── api/              # Next.js API Routes (Proxies & AI logic)
├── backend/              # FastAPI Application (Logic & Database)
│   ├── api/              # REST Endpoints (Chroma management)
│   ├── db/               # Database models (SQLite for task/web data)
│   ├── services/         # Core logic (ChromaManager, TaskManager)
│   └── main.py           # FastAPI entrypoint
├── components/           # React Components
│   ├── ai-elements/      # Specialized AI UI components (Reasoning, Sources)
│   └── ui/               # Base UI components (shadcn/ui)
├── lib/                  # Shared utilities and TypeScript types
├── notebooks/            # Offline RAG Pipeline (PubMed fetching & embedding)
└── public/               # Static assets
```

## 🏁 Getting Started

### Prerequisites

1.  **Node.js** (v20+) and **pnpm**
2.  **Python** (v3.12+) and **uv** (recommended for backend management)
3.  **LM Studio** running both the LLM and Embedding models at `http://localhost:1234/v1`

### Installation

1.  **Clone the repository:**
    ```bash
    git clone https://github.com/your-repo/aira.git
    cd aira
    ```

2.  **Install dependencies:**
    ```bash
    # Install frontend and root dependencies
    pnpm install

    # Install backend dependencies
    cd backend
    uv sync
    cd ..
    ```

### Running the Application

Start both the frontend and backend concurrently:

```bash
pnpm dev
```

- **Frontend:** [http://localhost:3131](http://localhost:3131)
- **Backend API:** [http://localhost:8888](http://localhost:8888)
- **API Docs:** [http://localhost:8888/docs](http://localhost:8888/docs)

## 📡 API Documentation (Backend)

The backend provides management endpoints for the vector database and background tasks.

### ChromaDB Management
- `POST /api/chroma/upload`: Upload a `.tar.gz` archive and start background import.
- `GET /api/chroma/stream/{task_id}`: SSE endpoint for real-time import progress.
- `GET /api/chroma/stats`: Retrieve database statistics (document count, collections, disk size).
- `POST /api/chroma/search`: Internal endpoint for vector search (used by RAG).
- `DELETE /api/chroma/data`: Clear all data from the vector database.

## 🧬 Medical Evidence Pipeline

The evidence database is generated offline to handle large-scale embedding efficiently.
1.  Use `notebooks/PubMed_RAG_Pipeline.ipynb` (or the `.py` script) on a GPU-enabled environment (like Google Colab).
2.  Configure your PubMed query and desired corpus size.
3.  The pipeline will generate a `chromadb/` directory and package it as a `.tar.gz` archive.
4.  Download the archive and upload it via the **Evidence** page in the AIRA dashboard.

## Pre-populated ChromaDB

Download pre-populated ChromeDB [here](https://huggingface.co/datasets/buddhilive/pubmed_medical_corpus/resolve/main/pubmed_chromadb_20260308_1803.tar.gz?download=true).

---

Built for the next generation of medical research. Open Source and Privacy-First.

