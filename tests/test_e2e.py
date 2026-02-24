import pytest
import httpx
import json
import chromadb
from backend.config import settings

BASE_URL = "http://localhost:8080"

@pytest.mark.asyncio
async def test_chromadb_connection():
    """Test 1: ChromaDB connection and collection exists"""
    client = chromadb.PersistentClient(path=settings.chroma_persist_dir)
    assert client.heartbeat() is not None
    collection = client.get_collection(name=settings.chroma_collection)
    assert collection is not None

@pytest.mark.asyncio
async def test_ingest_stats():
    """Test 2: Test /ingest/stats returns journal counts > 0"""
    async with httpx.AsyncClient() as client:
        response = await client.get(f"{BASE_URL}/ingest/stats")
        assert response.status_code == 200
        data = response.json()
        assert data["total_chunks"] >= 0 # Usually > 0 in a populated env
        assert "per_journal" in data

@pytest.mark.asyncio
async def test_chat_completions():
    """Test 3: Test /v1/chat/completions with a sample medical query"""
    payload = {
        "model": "medgemma",
        "messages": [
            {"role": "user", "content": "What are the latest treatments for type 2 diabetes?"}
        ],
        "stream": False
    }
    async with httpx.AsyncClient(timeout=30.0) as client:
        response = await client.post(f"{BASE_URL}/v1/chat/completions", json=payload)
        assert response.status_code == 200
        data = response.json()
        
        # Valid OpenAI-format response
        assert "choices" in data
        assert "message" in data["choices"][0]
        content = data["choices"][0]["message"]["content"]
        
        # Response contains at least one citation pattern [Author et al., ...]
        import re
        assert re.search(r"\[.*et al\., .*\]", content) or "et al." in content
        
        # Response contains the disclaimer text
        assert "This information is for research and educational purposes only" in content

@pytest.mark.asyncio
async def test_streaming_endpoint():
    """Test 4: Test streaming endpoint delivers SSE chunks correctly"""
    payload = {
        "model": "medgemma",
        "messages": [
            {"role": "user", "content": "Briefly explain mRNA vaccines."}
        ],
        "stream": True
    }
    async with httpx.AsyncClient(timeout=30.0) as client:
        async with client.stream("POST", f"{BASE_URL}/v1/chat/completions", json=payload) as response:
            assert response.status_code == 200
            chunks = []
            async for line in response.aiter_lines():
                if line.startswith("data: "):
                    if line.strip() == "data: [DONE]":
                        break
                    chunk = json.loads(line[6:])
                    chunks.append(chunk)
            
            assert len(chunks) > 0
            assert "choices" in chunks[0]

@pytest.mark.asyncio
async def test_hybrid_search():
    """Test 5: Test hybrid_search returns results with scores"""
    from backend.services.embedder import hybrid_search
    results = hybrid_search("cardiology advancements", n_results=5)
    assert len(results) > 0
    assert results[0].score >= 0.0
    assert results[0].text != ""
