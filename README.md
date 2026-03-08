# AIRA (Artificial Intelligence Research Agent)

AIRA is a modern, open-source AI-powered search and research engine specifically designed for Medical Research. It leverages local LLMs and a high-performance vector database to provide secure, private, and specialized assistance to medical researchers.

## 🚀 Key Features

- **AI-Powered Chat:** Advanced conversational interface with support for text, speech input, and file attachments.
- **Local Medical LLM:** Integrated with MedGemma (via LM Studio) for specialized medical knowledge and reasoning.
- **Evidence Database:** Direct management of PubMed-derived medical evidence using ChromaDB.
- **Archive Import/Export:** Easily swap between different versions of the evidence database by importing `.tar.gz` archives.
- **Real-time Monitoring:** SSE-based progress tracking for database operations and AI generations.
- **Modern UI:** Built with Next.js 16 and a custom suite of AI-optimized components (`ai-elements`).

## 🛠️ Tech Stack

### Frontend
- **Framework:** [Next.js 16](https://nextjs.org/) (App Router)
- **AI Integration:** [Vercel AI SDK](https://sdk.vercel.ai/docs) (`ai` and `@ai-sdk/react`)
- **Styling:** [Tailwind CSS 4](https://tailwindcss.com/)
- **UI Components:** [Radix UI](https://www.radix-ui.com/), [Lucide React](https://lucide.dev/), and custom `ai-elements`.
- **Animations:** [Motion](https://motion.dev/)

### Backend
- **Framework:** [FastAPI](https://fastapi.tiangolo.com/) (Python 3.12+)
- **Vector Database:** [ChromaDB](https://www.trychroma.com/)
- **ORM:** [SQLAlchemy](https://www.sqlalchemy.org/) with [aiosqlite](https://github.com/omnilib/aiosqlite)
- **Task Management:** Custom async task manager with SSE support.

### AI Engine
- **Local Inference:** [LM Studio](https://lmstudio.ai/) (Expected at `http://localhost:1234/v1`)
- **Recommended Model:** `medgemma-1.5-4b-it` (or any OpenAI-compatible medical model)

## 📂 Project Structure

```text
aira/
├── app/                  # Next.js App Router (Frontend)
│   ├── (private)/        # Protected routes (Chat, Evidence, Dashboard)
│   └── api/              # API Route Handlers (Proxies to Backend)
├── backend/              # FastAPI Application (Logic & Database)
│   ├── api/              # REST Endpoints (Chroma management)
│   ├── db/               # Database models and session management
│   ├── services/         # Business logic (ChromaManager, TaskManager)
│   └── main.py           # FastAPI entrypoint
├── components/           # React Components
│   ├── ai-elements/      # Specialized AI UI components
│   └── ui/               # Base UI components (shadcn/ui)
├── lib/                  # Shared utilities and type definitions
├── notebooks/            # RAG Pipeline development (PubMed processing)
└── public/               # Static assets
```

## 🏁 Getting Started

### Prerequisites

1.  **Node.js** (v20+) and **pnpm**
2.  **Python** (v3.12+) and **uv** (recommended)
3.  **LM Studio** running a model at `http://localhost:1234/v1`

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

You can start both the frontend and backend concurrently using the root dev command:

```bash
pnpm dev
```

- **Frontend:** [http://localhost:3131](http://localhost:3131)
- **Backend API:** [http://localhost:8888](http://localhost:8888)
- **API Docs:** [http://localhost:8888/docs](http://localhost:8888/docs)

## 📡 API Documentation (Backend)

The backend provides endpoints primarily for managing the vector database and background tasks.

### ChromaDB Management
- `POST /api/chroma/upload`: Upload a `.tar.gz` archive and begin the import process.
- `GET /api/chroma/stream/{task_id}`: Subscribe to SSE for real-time import progress.
- `GET /api/chroma/stats`: Retrieve current database statistics (collection info, document count, disk size).
- `DELETE /api/chroma/data`: Clear all data from the vector database.
- `DELETE /api/chroma/tasks/{task_id}`: Cancel a running import task.

## 🧬 Medical Evidence Pipeline

The evidence database used by AIRA is generated from PubMed data. You can find the processing scripts and notebooks in the `notebooks/` directory. These scripts handle:
1.  Fetching medical abstracts from PubMed.
2.  Chunking and embedding text.
3.  Generating a ChromaDB Persistent Directory.
4.  Archiving the directory for upload via the AIRA Evidence dashboard.

---

Built for researchers, by researchers. Open Source and Privacy-First.
