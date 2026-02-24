# AIRA (Artifcial Intelligence Research Agent)

AIRA is an Open Source AI powered search engine for Medical Research.

### Backend Project Structure
backend/
├── db/
│   ├── __init__.py
│   ├── database.py      # Async SQLAlchemy setup
│   └── models.py        # CrawlData model
├── services/
│   ├── __init__.py
│   ├── task_manager.py  # Task tracking
│   └── crawler.py       # Crawl4AI integration
├── api/
│   ├── __init__.py
│   └── crawler.py       # REST endpoints
├── main.py              # Modified with router & lifecycle
├── dev.db              # SQLite database (auto-created)
└── pyproject.toml      # Updated dependencies
