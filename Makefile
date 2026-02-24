.PHONY: setup crawl dev backend test

# Install all dependencies
setup:
	pnpm install
	cd backend && uv sync

# Trigger full journal crawl via API
crawl:
	curl -X POST http://localhost:8888/ingest/all

# Start frontend in dev mode
dev:
	pnpm dev

# Start backend in dev mode
backend:
	cd backend && uv run uvicorn main:app --reload --port 8888

# Run pytest
test:
	pytest tests/test_e2e.py
