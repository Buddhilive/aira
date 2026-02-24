"""
Crawler service integrating Crawl4AI with task management and database persistence.

Performs web crawling with real-time progress updates via SSE.
"""

import asyncio
from crawl4ai import AsyncWebCrawler, BrowserConfig, CrawlerRunConfig, CacheMode
from sqlalchemy.ext.asyncio import AsyncSession

from db.models import CrawlData
from services.task_manager import task_manager, ProgressMessage, TaskStatus


class CrawlerService:
    """
    Service for web crawling with progress tracking.

    Uses Crawl4AI's AsyncWebCrawler to extract content from URLs.
    Sends progress updates to task manager for SSE streaming.
    Saves results to SQLite database via SQLAlchemy.
    """

    def __init__(self):
        # Browser configuration (reusable)
        self.browser_config = BrowserConfig(
            headless=True, viewport_width=1920, viewport_height=1080, verbose=False
        )

    async def crawl_url(self, task_id: str, url: str, db: AsyncSession):
        """
        Crawl a URL and save to database with progress updates.

        This is the main background task that:
        1. Updates task status
        2. Performs the crawl
        3. Sends progress updates via SSE
        4. Saves to database
        5. Handles errors and cleanup

        Args:
            task_id: UUID of the task
            url: URL to crawl
            db: Database session

        Raises:
            asyncio.CancelledError: If task is cancelled
            Exception: On crawl or database errors
        """
        try:
            # Update status to running
            await task_manager.update_status(task_id, TaskStatus.RUNNING)
            await task_manager.send_progress(
                task_id, ProgressMessage(type="status", message=f"Starting crawl of {url}")
            )

            # Configure crawler for this request
            crawler_config = CrawlerRunConfig(
                cache_mode=CacheMode.BYPASS,
                remove_overlay_elements=True,
                wait_for_images=True,
                screenshot=False,  # Can enable later if needed
                page_timeout=30000,  # 30 second timeout
            )

            # Progress: Initializing browser
            await task_manager.send_progress(
                task_id, ProgressMessage(type="progress", message="Initializing browser")
            )

            # Perform crawl with async context manager
            async with AsyncWebCrawler(config=self.browser_config) as crawler:
                # Progress: Fetching page
                await task_manager.send_progress(
                    task_id, ProgressMessage(type="progress", message="Fetching page")
                )

                result = await crawler.arun(url=url, config=crawler_config)

                # Check for cancellation
                task_info = await task_manager.get_task(task_id)
                if task_info and task_info.status == TaskStatus.CANCELLED:
                    return

                if not result.success:
                    raise Exception(result.error_message or "Crawl failed")

                # Progress: Processing content
                await task_manager.send_progress(
                    task_id, ProgressMessage(type="progress", message="Processing content")
                )

                # Extract metadata
                metadata = {
                    "title": result.metadata.get("title", "") if result.metadata else "",
                    "description": (
                        result.metadata.get("description", "") if result.metadata else ""
                    ),
                    "links_count": (
                        len(result.links.get("internal", []))
                        + len(result.links.get("external", []))
                        if result.links
                        else 0
                    ),
                    "images_count": (
                        len(result.media.get("images", [])) if result.media else 0
                    ),
                    "status_code": result.status_code,
                }

                # Save to database
                await task_manager.send_progress(
                    task_id, ProgressMessage(type="progress", message="Saving to database")
                )

                crawl_data = CrawlData(
                    url=result.url,
                    markdown=str(result.markdown) if result.markdown else None,
                    html=result.html,
                    crawl_metadata=metadata,
                )

                db.add(crawl_data)
                await db.commit()
                await db.refresh(crawl_data)

                # Update task with result
                await task_manager.set_result(task_id, crawl_data.id)
                await task_manager.update_status(task_id, TaskStatus.COMPLETED)

                # Send completion message
                await task_manager.send_progress(
                    task_id,
                    ProgressMessage(
                        type="complete",
                        message="Crawl completed successfully",
                        data={
                            "data_id": crawl_data.id,
                            "title": metadata["title"],
                            "content_length": (
                                len(result.markdown) if result.markdown else 0
                            ),
                        },
                    ),
                )

        except asyncio.CancelledError:
            # Task was cancelled
            await task_manager.update_status(task_id, TaskStatus.CANCELLED)
            await task_manager.send_progress(
                task_id, ProgressMessage(type="error", message="Crawl cancelled")
            )
            raise  # Re-raise to properly cleanup asyncio task

        except Exception as e:
            # Handle errors
            error_msg = str(e)
            await task_manager.set_error(task_id, error_msg)
            await task_manager.update_status(task_id, TaskStatus.FAILED)
            await task_manager.send_progress(
                task_id, ProgressMessage(type="error", message=f"Crawl failed: {error_msg}")
            )


# Global service instance
crawler_service = CrawlerService()
