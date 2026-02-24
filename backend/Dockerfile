# syntax=docker/dockerfile:1
# ============================================================
# FastAPI Backend
# ============================================================
FROM python:3.12-slim AS base

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

RUN apt-get update && \
    apt-get install -y --no-install-recommends \
    build-essential \
    curl \
    && rm -rf /var/lib/apt/lists/*

COPY --from=ghcr.io/astral-sh/uv:latest /uv /uvx /usr/local/bin/

WORKDIR /app

# 1) Copy only dependency manifests first (cache-friendly)
COPY pyproject.toml uv.lock ./

# 2) Install deps with BuildKit cache mount → downloads are cached across builds
RUN --mount=type=cache,target=/root/.cache/uv \
    uv sync --frozen --no-dev

# 3) Copy application code (changes here won't re-download deps)
COPY . .

RUN groupadd --system appuser && \
    useradd --create-home --system --gid appuser appuser && \
    mkdir -p /app/data && \
    chown -R appuser:appuser /app

USER appuser

EXPOSE 8888

CMD ["uv", "run", "uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8888"]
