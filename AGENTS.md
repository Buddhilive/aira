Stack:
  Frontend  → Next.js 16 (App Router) + Vercel AI SDK v6 + @ai-sdk/langchain + OpenAI SDK (custom base URL)
  UI        → assistant-ui (Vercel AI Elements) + Tailwind CSS + shadcn/ui
  Agent     → LangGraph.js (frontend) calling FastAPI backend via streaming
  Backend   → FastAPI + LangGraph (Python) + Crawl4AI + ChromaDB + llama-cpp-python (GGUF)
  LLM       → MedGemma 1.5 4B (GGUF Q3_K_S) via llama-cpp-python (local CPU/GPU)
  Embeddings→ sentence-transformers (SPECTER2) via FastAPI
  Vector DB → ChromaDB (persistent, local disk)
  Task Queue→ SQLite + asyncio background worker (no Redis/Celery)
  Crawling  → Crawl4AI (async, on-demand + background jobs) for top 10 OA journals

Top 10 Open Access Medical Journals to crawl:
  1. PLOS Medicine             → plos.org/medicine
  2. BMC Medicine              → biomedcentral.com/bmcmed
  3. npj Digital Medicine      → nature.com/npjdigitalmed
  4. JMIR Medical Informatics  → medinform.jmir.org
  5. JMIR AI                   → ai.jmir.org
  6. BMJ Open                  → bmjopen.bmj.com
  7. eLife                     → elifesciences.org
  8. Cureus                    → cureus.com
  9. PubMed Central (PMC OA)   → pmc.ncbi.nlm.nih.gov (API-based)
 10. Radiology: AI (RSNA)      → pubs.rsna.org/journal/ryai