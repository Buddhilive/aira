.PHONY: setup crawl dev test build up logs

# Install all dependencies
setup:
	pnpm install
	pip install -r backend/requirements.txt

# Trigger full journal crawl via API
crawl:
	curl -X POST http://localhost:8888/ingest/crawl

# Start all services in dev mode
dev:
	npm run dev

# Run pytest
test:
	pytest tests/test_e2e.py

# Docker Compose commands
build:
	docker compose build

up:
	docker compose up -d

logs:
	docker compose logs -f
