"""
Medical Journal Crawling Service using Crawl4AI.

Crawls 10 open-access medical journal sources asynchronously using three
strategies (sitemap, deep_crawl, NCBI API) and returns structured
CrawledDocument objects with clean LLM-ready markdown.

Usage:
    from services.crawler import crawl_journal, crawl_all_journals

    docs = await crawl_journal("plos_medicine")
    all_docs = await crawl_all_journals()
"""

from __future__ import annotations

import asyncio
import logging
import re
import xml.etree.ElementTree as ET
from datetime import datetime
from typing import Any

import httpx
from crawl4ai import (
    AsyncWebCrawler,
    BM25ContentFilter,
    BrowserConfig,
    CacheMode,
    CrawlerRunConfig,
    DefaultMarkdownGenerator,
)
from pydantic import BaseModel, Field

logger = logging.getLogger(__name__)

# ── Journal Source Configurations ────────────────────────────────────────────

JOURNAL_SOURCES: dict[str, dict[str, Any]] = {
    "plos_medicine": {
        "url": "https://journals.plos.org/plosmedicine/",
        "sitemap": "https://journals.plos.org/plosmedicine/sitemap.xml",
        "strategy": "sitemap",
        "journal_name": "PLOS Medicine",
    },
    "bmc_medicine": {
        "url": "https://bmcmedicine.biomedcentral.com/",
        "strategy": "deep_crawl",
        "max_pages": 200,
        "journal_name": "BMC Medicine",
    },
    "npj_digital_medicine": {
        "url": "https://www.nature.com/npjdigitalmed/",
        "strategy": "deep_crawl",
        "max_pages": 150,
        "journal_name": "npj Digital Medicine",
    },
    "jmir_informatics": {
        "url": "https://medinform.jmir.org/",
        "strategy": "deep_crawl",
        "max_pages": 200,
        "journal_name": "JMIR Medical Informatics",
    },
    "jmir_ai": {
        "url": "https://ai.jmir.org/",
        "strategy": "deep_crawl",
        "max_pages": 100,
        "journal_name": "JMIR AI",
    },
    "bmj_open": {
        "url": "https://bmjopen.bmj.com/",
        "strategy": "deep_crawl",
        "max_pages": 200,
        "journal_name": "BMJ Open",
    },
    "elife": {
        "url": "https://elifesciences.org/",
        "sitemap": "https://elifesciences.org/sitemap.xml",
        "strategy": "sitemap",
        "journal_name": "eLife",
    },
    "cureus": {
        "url": "https://www.cureus.com/",
        "strategy": "deep_crawl",
        "max_pages": 200,
        "journal_name": "Cureus",
    },
    "pmc_oa": {
        "url": "https://pmc.ncbi.nlm.nih.gov/",
        "strategy": "api",
        "api_endpoint": "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/",
        "search_term": "open access[filter]",
        "max_results": 1000,
        "journal_name": "PubMed Central (Open Access)",
    },
    "rsna_ai": {
        "url": "https://pubs.rsna.org/journal/ryai",
        "strategy": "deep_crawl",
        "max_pages": 100,
        "journal_name": "Radiology: Artificial Intelligence",
    },
}

# ── Pydantic Models ─────────────────────────────────────────────────────────


class CrawledDocument(BaseModel):
    """A single crawled and parsed medical article."""

    title: str = ""
    authors: list[str] = Field(default_factory=list)
    abstract: str = ""
    full_text: str = ""
    doi: str = ""
    publication_date: str = ""
    journal_name: str = ""
    url: str = ""
    source_key: str = ""


class CrawlResult(BaseModel):
    """Aggregate result from crawling a single journal source."""

    source_key: str
    journal_name: str
    documents: list[CrawledDocument] = Field(default_factory=list)
    total_attempted: int = 0
    total_success: int = 0
    total_failed: int = 0
    errors: list[str] = Field(default_factory=list)
    duration_seconds: float = 0.0


# ── Rate-limiting helpers ───────────────────────────────────────────────────

MIN_DELAY_SECONDS = 2.0
MAX_RETRIES = 3


async def _backoff_delay(attempt: int) -> None:
    """Exponential backoff: 2s, 4s, 8s …"""
    delay = MIN_DELAY_SECONDS * (2**attempt)
    logger.debug("Rate-limit delay: %.1fs (attempt %d)", delay, attempt)
    await asyncio.sleep(delay)


# ── Metadata extraction helpers ─────────────────────────────────────────────


def _extract_metadata_from_markdown(
    markdown: str,
    source_url: str,
    journal_name: str,
    source_key: str,
) -> CrawledDocument:
    """
    Best-effort extraction of structured fields from markdown content.

    Looks for common patterns in article markdown: title from first H1,
    DOI from doi.org links, authors from bylines, and abstract sections.
    """
    doc = CrawledDocument(
        url=source_url,
        journal_name=journal_name,
        source_key=source_key,
        full_text=markdown,
    )

    # Title: first H1 heading
    title_match = re.search(r"^#\s+(.+)$", markdown, re.MULTILINE)
    if title_match:
        doc.title = title_match.group(1).strip()

    # DOI
    doi_match = re.search(r"(10\.\d{4,}/[^\s\])\">]+)", markdown)
    if doi_match:
        doc.doi = doi_match.group(1).strip().rstrip(".,;")

    # Authors: look for patterns like "Authors: ..." or byline-style lists
    author_match = re.search(
        r"(?:Authors?|By|Written by)[:\s]+(.+?)(?:\n|$)",
        markdown,
        re.IGNORECASE,
    )
    if author_match:
        raw = author_match.group(1)
        authors = [a.strip() for a in re.split(r"[,;&]| and ", raw) if a.strip()]
        doc.authors = [a for a in authors if len(a) > 1 and not a.startswith("http")]

    # Abstract
    abstract_match = re.search(
        r"(?:#+\s*Abstract|Abstract)[:\s]*\n([\s\S]*?)(?=\n#+\s|\n---|\Z)",
        markdown,
        re.IGNORECASE,
    )
    if abstract_match:
        doc.abstract = abstract_match.group(1).strip()[:3000]

    # Publication date
    date_match = re.search(
        r"(?:Published|Date|Published online)[:\s]*(\d{4}[-/]\d{1,2}[-/]\d{1,2})",
        markdown,
        re.IGNORECASE,
    )
    if date_match:
        doc.publication_date = date_match.group(1).strip()

    return doc


# ── Crawl4AI browser config ────────────────────────────────────────────────


def _make_browser_config() -> BrowserConfig:
    return BrowserConfig(
        headless=True,
        verbose=False,
        extra_args=["--disable-gpu", "--no-sandbox"],
    )


def _make_run_config() -> CrawlerRunConfig:
    return CrawlerRunConfig(
        cache_mode=CacheMode.BYPASS,
        markdown_generator=DefaultMarkdownGenerator(
            content_filter=BM25ContentFilter(
                user_query="medical research article abstract methods results",
                bm25_threshold=1.0,
            ),
        ),
        excluded_tags=["nav", "header", "footer", "aside", "script", "style"],
        page_timeout=60000,
    )


# ── Strategy: Sitemap Crawl ────────────────────────────────────────────────


async def _fetch_sitemap_urls(
    sitemap_url: str,
    max_urls: int = 200,
) -> list[str]:
    """Parse a sitemap XML and return article URLs."""
    urls: list[str] = []
    try:
        async with httpx.AsyncClient(timeout=30.0) as client:
            resp = await client.get(sitemap_url, follow_redirects=True)
            resp.raise_for_status()

        root = ET.fromstring(resp.text)
        ns = {"sm": "http://www.sitemaps.org/schemas/sitemap/0.9"}

        for url_elem in root.findall(".//sm:url/sm:loc", ns):
            if url_elem.text:
                loc = url_elem.text.strip()
                # Filter for article-like URLs (heuristic)
                if any(
                    kw in loc.lower()
                    for kw in ["article", "doi", "/10.", "full", "research"]
                ):
                    urls.append(loc)
                    if len(urls) >= max_urls:
                        break

        # If no article-specific URLs found, take all URLs
        if not urls:
            for url_elem in root.findall(".//sm:url/sm:loc", ns):
                if url_elem.text:
                    urls.append(url_elem.text.strip())
                    if len(urls) >= max_urls:
                        break

        logger.info("Sitemap %s yielded %d URLs", sitemap_url, len(urls))
    except Exception as exc:
        logger.error("Failed to fetch sitemap %s: %s", sitemap_url, exc)

    return urls


async def _crawl_sitemap(
    source_key: str,
    config: dict[str, Any],
) -> list[CrawledDocument]:
    """Crawl articles discovered via sitemap XML."""
    sitemap_url = config.get("sitemap", "")
    journal_name = config.get("journal_name", source_key)
    urls = await _fetch_sitemap_urls(sitemap_url)

    if not urls:
        logger.warning("[%s] No URLs found in sitemap", source_key)
        return []

    return await _crawl_url_list(urls, source_key, journal_name)


# ── Strategy: Deep Crawl ───────────────────────────────────────────────────


async def _crawl_deep(
    source_key: str,
    config: dict[str, Any],
) -> list[CrawledDocument]:
    """
    Deep-crawl a journal's homepage: first crawl the listing page to
    discover article links, then crawl each article page.
    """
    base_url = config["url"]
    max_pages = config.get("max_pages", 100)
    journal_name = config.get("journal_name", source_key)

    # Step 1: crawl the listing page to discover article links
    logger.info("[%s] Deep-crawl: discovering links from %s", source_key, base_url)

    discovered_urls: list[str] = []
    browser_cfg = _make_browser_config()
    run_cfg = CrawlerRunConfig(
        cache_mode=CacheMode.BYPASS,
        excluded_tags=["nav", "header", "footer", "aside", "script", "style"],
        page_timeout=60000,
    )

    try:
        async with AsyncWebCrawler(config=browser_cfg) as crawler:
            result = await crawler.arun(url=base_url, config=run_cfg)

            if result.links:
                internal = result.links.get("internal", [])
                for link in internal:
                    href = link.get("href", "") if isinstance(link, dict) else str(link)
                    if not href:
                        continue
                    # Heuristic: article URLs typically contain these patterns
                    if any(
                        kw in href.lower()
                        for kw in [
                            "article",
                            "doi",
                            "/10.",
                            "full",
                            "research",
                            "papers",
                        ]
                    ):
                        # Make absolute
                        if href.startswith("/"):
                            from urllib.parse import urljoin

                            href = urljoin(base_url, href)
                        if href.startswith("http"):
                            discovered_urls.append(href)

    except Exception as exc:
        logger.error("[%s] Failed to discover links: %s", source_key, exc)
        return []

    # Deduplicate and limit
    discovered_urls = list(dict.fromkeys(discovered_urls))[:max_pages]
    logger.info(
        "[%s] Discovered %d article URLs (max %d)",
        source_key,
        len(discovered_urls),
        max_pages,
    )

    if not discovered_urls:
        logger.warning("[%s] No article URLs discovered", source_key)
        return []

    # Step 2: crawl each article page
    return await _crawl_url_list(discovered_urls, source_key, journal_name)


# ── Strategy: PMC / NCBI E-utilities API ────────────────────────────────────


async def _crawl_pmc_api(
    source_key: str,
    config: dict[str, Any],
) -> list[CrawledDocument]:
    """
    Fetch open-access articles from PubMed Central using NCBI E-utilities
    (esearch → efetch). No browser crawling needed.
    """
    from config import settings

    api_base = config.get(
        "api_endpoint", "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/"
    )
    search_term = config.get("search_term", "open access[filter]")
    max_results = config.get("max_results", 1000)
    journal_name = config.get("journal_name", "PubMed Central (Open Access)")

    api_key = settings.ncbi_api_key if hasattr(settings, "ncbi_api_key") else ""

    documents: list[CrawledDocument] = []

    async with httpx.AsyncClient(timeout=60.0) as client:
        # ── Step 1: esearch — find PMCIDs ──
        esearch_params: dict[str, Any] = {
            "db": "pmc",
            "term": search_term,
            "retmax": min(max_results, 500),  # NCBI caps at 10k, we batch
            "retmode": "json",
            "sort": "pub_date",
            "usehistory": "y",
        }
        if api_key:
            esearch_params["api_key"] = api_key

        logger.info("[%s] Searching PMC: '%s'", source_key, search_term)
        try:
            search_resp = await client.get(
                f"{api_base}esearch.fcgi", params=esearch_params
            )
            search_resp.raise_for_status()
            search_data = search_resp.json()
        except Exception as exc:
            logger.error("[%s] PMC esearch failed: %s", source_key, exc)
            return []

        esearch_result = search_data.get("esearchresult", {})
        id_list = esearch_result.get("idlist", [])
        web_env = esearch_result.get("webenv", "")
        query_key = esearch_result.get("querykey", "")

        if not id_list:
            logger.warning("[%s] No PMC articles found", source_key)
            return []

        logger.info("[%s] Found %d PMC IDs", source_key, len(id_list))

        # ── Step 2: efetch — retrieve article XML in batches ──
        batch_size = 50
        total_to_fetch = min(len(id_list), max_results)

        for batch_start in range(0, total_to_fetch, batch_size):
            batch_ids = id_list[batch_start : batch_start + batch_size]

            efetch_params: dict[str, Any] = {
                "db": "pmc",
                "rettype": "xml",
                "retmode": "xml",
            }
            if api_key:
                efetch_params["api_key"] = api_key

            # Use WebEnv for efficiency if available
            if web_env and query_key:
                efetch_params["WebEnv"] = web_env
                efetch_params["query_key"] = query_key
                efetch_params["retstart"] = batch_start
                efetch_params["retmax"] = len(batch_ids)
            else:
                efetch_params["id"] = ",".join(batch_ids)

            try:
                await asyncio.sleep(MIN_DELAY_SECONDS)  # NCBI rate limit
                fetch_resp = await client.get(
                    f"{api_base}efetch.fcgi", params=efetch_params
                )
                fetch_resp.raise_for_status()
                xml_content = fetch_resp.text
            except Exception as exc:
                logger.error(
                    "[%s] PMC efetch batch %d failed: %s",
                    source_key,
                    batch_start,
                    exc,
                )
                continue

            # Parse each article from the XML
            batch_docs = _parse_pmc_xml(xml_content, journal_name, source_key)
            documents.extend(batch_docs)

            logger.info(
                "[%s] Fetched batch %d–%d: %d articles",
                source_key,
                batch_start,
                batch_start + len(batch_ids),
                len(batch_docs),
            )

    logger.info("[%s] Total PMC articles fetched: %d", source_key, len(documents))
    return documents


def _parse_pmc_xml(
    xml_text: str,
    journal_name: str,
    source_key: str,
) -> list[CrawledDocument]:
    """Parse NCBI PMC efetch XML into CrawledDocument objects."""
    docs: list[CrawledDocument] = []

    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError as exc:
        logger.error("Failed to parse PMC XML: %s", exc)
        return docs

    for article in root.findall(".//article"):
        try:
            # Title
            title_elem = article.find(".//article-title")
            title = _xml_text(title_elem) if title_elem is not None else ""

            # Authors
            authors: list[str] = []
            for contrib in article.findall(".//contrib[@contrib-type='author']"):
                surname = contrib.findtext("name/surname", "")
                given = contrib.findtext("name/given-names", "")
                if surname:
                    authors.append(f"{given} {surname}".strip())

            # Abstract
            abstract_elem = article.find(".//abstract")
            abstract = _xml_text(abstract_elem) if abstract_elem is not None else ""

            # Full body text
            body_elem = article.find(".//body")
            full_text = _xml_text(body_elem) if body_elem is not None else ""

            # DOI
            doi = ""
            for aid in article.findall(".//article-id"):
                if aid.get("pub-id-type") == "doi":
                    doi = aid.text or ""
                    break

            # Publication date
            pub_date = ""
            date_elem = article.find(".//pub-date[@pub-type='epub']")
            if date_elem is None:
                date_elem = article.find(".//pub-date")
            if date_elem is not None:
                year = date_elem.findtext("year", "")
                month = date_elem.findtext("month", "01")
                day = date_elem.findtext("day", "01")
                if year:
                    pub_date = f"{year}-{month.zfill(2)}-{day.zfill(2)}"

            # PMC ID for URL
            pmc_id = ""
            for aid in article.findall(".//article-id"):
                if aid.get("pub-id-type") == "pmc":
                    pmc_id = aid.text or ""
                    break

            url = f"https://pmc.ncbi.nlm.nih.gov/articles/PMC{pmc_id}/" if pmc_id else ""

            if title or full_text:  # Only include articles with content
                docs.append(
                    CrawledDocument(
                        title=title,
                        authors=authors,
                        abstract=abstract,
                        full_text=full_text or abstract,
                        doi=doi,
                        publication_date=pub_date,
                        journal_name=journal_name,
                        url=url,
                        source_key=source_key,
                    )
                )
        except Exception as exc:
            logger.debug("Skipping malformed PMC article: %s", exc)
            continue

    return docs


def _xml_text(element: Any) -> str:
    """Recursively extract all text from an XML element."""
    if element is None:
        return ""
    return " ".join((element.itertext())).strip()


# ── Shared URL-list crawler ─────────────────────────────────────────────────


async def _crawl_url_list(
    urls: list[str],
    source_key: str,
    journal_name: str,
) -> list[CrawledDocument]:
    """Crawl a list of URLs sequentially with rate limiting and retries."""
    documents: list[CrawledDocument] = []
    browser_cfg = _make_browser_config()
    run_cfg = _make_run_config()

    async with AsyncWebCrawler(config=browser_cfg) as crawler:
        for idx, url in enumerate(urls):
            doc: CrawledDocument | None = None

            for attempt in range(MAX_RETRIES):
                try:
                    # Rate limiting
                    if idx > 0 or attempt > 0:
                        await _backoff_delay(attempt)

                    result = await crawler.arun(url=url, config=run_cfg)

                    # Extract markdown content
                    content = ""
                    if result.markdown:
                        if hasattr(result.markdown, "fit_markdown"):
                            content = result.markdown.fit_markdown or ""
                        if not content and hasattr(result.markdown, "raw_markdown"):
                            content = result.markdown.raw_markdown or ""
                        if not content and isinstance(result.markdown, str):
                            content = result.markdown

                    if not content:
                        logger.debug(
                            "[%s] No content extracted from %s (attempt %d)",
                            source_key,
                            url,
                            attempt + 1,
                        )
                        continue

                    doc = _extract_metadata_from_markdown(
                        markdown=content,
                        source_url=url,
                        journal_name=journal_name,
                        source_key=source_key,
                    )

                    # Enrich with result metadata if available
                    if hasattr(result, "metadata") and result.metadata:
                        meta = result.metadata
                        if not doc.title and meta.get("title"):
                            doc.title = meta["title"]
                        if meta.get("published_time"):
                            doc.publication_date = meta["published_time"]

                    break  # Success

                except Exception as exc:
                    logger.warning(
                        "[%s] Error crawling %s (attempt %d/%d): %s",
                        source_key,
                        url,
                        attempt + 1,
                        MAX_RETRIES,
                        exc,
                    )
                    if attempt == MAX_RETRIES - 1:
                        logger.error(
                            "[%s] Giving up on %s after %d attempts",
                            source_key,
                            url,
                            MAX_RETRIES,
                        )

            if doc and doc.full_text:
                documents.append(doc)

            # Progress logging every 25 articles
            if (idx + 1) % 25 == 0:
                logger.info(
                    "[%s] Progress: %d/%d URLs crawled (%d docs collected)",
                    source_key,
                    idx + 1,
                    len(urls),
                    len(documents),
                )

    return documents


# ── Public API ──────────────────────────────────────────────────────────────


async def crawl_journal(source_key: str) -> list[CrawledDocument]:
    """
    Crawl a single journal source and return structured documents.

    Args:
        source_key: Key from JOURNAL_SOURCES dict.

    Returns:
        List of CrawledDocument objects with extracted metadata.

    Raises:
        ValueError: If source_key is not in JOURNAL_SOURCES.
    """
    if source_key not in JOURNAL_SOURCES:
        raise ValueError(
            f"Unknown journal source '{source_key}'. "
            f"Valid keys: {list(JOURNAL_SOURCES.keys())}"
        )

    config = JOURNAL_SOURCES[source_key]
    strategy = config["strategy"]
    journal_name = config.get("journal_name", source_key)

    logger.info(
        "Starting crawl of '%s' (strategy=%s, journal=%s)",
        source_key,
        strategy,
        journal_name,
    )
    start_time = datetime.utcnow()

    if strategy == "sitemap":
        documents = await _crawl_sitemap(source_key, config)
    elif strategy == "deep_crawl":
        documents = await _crawl_deep(source_key, config)
    elif strategy == "api":
        documents = await _crawl_pmc_api(source_key, config)
    else:
        raise ValueError(f"Unknown crawl strategy: {strategy}")

    elapsed = (datetime.utcnow() - start_time).total_seconds()
    logger.info(
        "Completed crawl of '%s': %d documents in %.1fs",
        source_key,
        len(documents),
        elapsed,
    )

    return documents


async def crawl_all_journals() -> dict[str, list[CrawledDocument]]:
    """
    Crawl all configured journal sources sequentially.

    Returns a dict mapping source_key → list of CrawledDocument.
    Sources are crawled one at a time to avoid IP blocking.
    """
    all_results: dict[str, list[CrawledDocument]] = {}
    total_start = datetime.utcnow()

    for idx, source_key in enumerate(JOURNAL_SOURCES, 1):
        logger.info(
            "=== Crawling journal %d/%d: %s ===",
            idx,
            len(JOURNAL_SOURCES),
            source_key,
        )

        try:
            documents = await crawl_journal(source_key)
            all_results[source_key] = documents
            logger.info(
                "[%s] Success: %d documents collected",
                source_key,
                len(documents),
            )
        except Exception as exc:
            logger.error("[%s] Failed: %s", source_key, exc)
            all_results[source_key] = []

        # Brief pause between journals
        if idx < len(JOURNAL_SOURCES):
            await asyncio.sleep(5.0)

    total_elapsed = (datetime.utcnow() - total_start).total_seconds()
    total_docs = sum(len(docs) for docs in all_results.values())
    logger.info(
        "=== All journals complete: %d total documents in %.1fs ===",
        total_docs,
        total_elapsed,
    )

    return all_results
