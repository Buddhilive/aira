"""
Web crawling service using Crawl4AI.

Crawls medical journal URLs asynchronously, extracts article text
and metadata, and returns structured results for embedding.
"""

from __future__ import annotations

import asyncio
from dataclasses import dataclass, field
from typing import Any

from crawl4ai import (
    AsyncWebCrawler,
    BrowserConfig,
    CacheMode,
    CrawlerRunConfig,
    DefaultMarkdownGenerator,
    PruningContentFilter,
)


@dataclass
class CrawlResult:
    url: str
    title: str
    content: str
    metadata: dict[str, Any] = field(default_factory=dict)
    success: bool = True
    error: str | None = None


DEFAULT_JOURNAL_URLS: list[str] = [
    "https://journals.plos.org/plosmedicine/",
    "https://bmcmedicine.biomedcentral.com/articles",
    "https://www.nature.com/npjdigitalmed/",
    "https://medinform.jmir.org/",
    "https://ai.jmir.org/",
    "https://bmjopen.bmj.com/",
    "https://elifesciences.org/",
    "https://www.cureus.com/",
    "https://pmc.ncbi.nlm.nih.gov/",
    "https://pubs.rsna.org/journal/ryai",
]


async def crawl_single_url(
    crawler: AsyncWebCrawler,
    url: str,
    run_config: CrawlerRunConfig,
) -> CrawlResult:
    try:
        result = await crawler.arun(url=url, config=run_config)

        title = ""
        if hasattr(result, "metadata") and result.metadata:
            title = result.metadata.get("title", "")

        content = ""
        if result.markdown:
            if hasattr(result.markdown, "fit_markdown"):
                content = result.markdown.fit_markdown or ""
            elif hasattr(result.markdown, "raw_markdown"):
                content = result.markdown.raw_markdown or ""
            elif isinstance(result.markdown, str):
                content = result.markdown

        if not content:
            return CrawlResult(
                url=url, title=title, content="",
                success=False, error="No content extracted",
            )

        metadata = {"source_url": url, "title": title}
        if hasattr(result, "metadata") and result.metadata:
            metadata.update(result.metadata)

        return CrawlResult(
            url=url, title=title or url, content=content, metadata=metadata,
        )
    except Exception as e:
        return CrawlResult(
            url=url, title="", content="", success=False, error=str(e),
        )


async def crawl_urls(
    urls: list[str] | None = None,
    max_pages: int = 10,
) -> list[CrawlResult]:
    """
    Crawl a list of URLs using Crawl4AI's AsyncWebCrawler.

    Args:
        urls: URLs to crawl. Defaults to the 10 OA medical journals.
        max_pages: Max pages to crawl per URL.
    """
    if urls is None:
        urls = DEFAULT_JOURNAL_URLS

    browser_config = BrowserConfig(headless=True, verbose=False)

    run_config = CrawlerRunConfig(
        cache_mode=CacheMode.BYPASS,
        markdown_generator=DefaultMarkdownGenerator(
            content_filter=PruningContentFilter(
                threshold=0.4,
                threshold_type="fixed",
            ),
        ),
        excluded_tags=["nav", "header", "footer", "aside"],
        page_timeout=30000,
    )

    results: list[CrawlResult] = []
    async with AsyncWebCrawler(config=browser_config) as crawler:
        semaphore = asyncio.Semaphore(3)

        async def _crawl_with_limit(url: str) -> CrawlResult:
            async with semaphore:
                return await crawl_single_url(crawler, url, run_config)

        tasks = [_crawl_with_limit(url) for url in urls]
        results = await asyncio.gather(*tasks)

    return list(results)
