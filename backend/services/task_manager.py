"""
In-memory task tracking system for async crawl operations.

Manages task lifecycle, progress queues for SSE streaming, and task cancellation.
"""

import asyncio
import uuid
from typing import Dict, Optional
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from enum import Enum


class TaskStatus(Enum):
    """Task execution status"""

    PENDING = "pending"
    RUNNING = "running"
    COMPLETED = "completed"
    FAILED = "failed"
    CANCELLED = "cancelled"


@dataclass
class ProgressMessage:
    """Progress update message for SSE streaming"""

    type: str  # "status", "progress", "complete", "error"
    message: str
    timestamp: datetime = field(default_factory=datetime.utcnow)
    data: Optional[dict] = None

    def to_dict(self):
        """Convert to JSON-serializable dict"""
        return {
            "type": self.type,
            "message": self.message,
            "timestamp": self.timestamp.isoformat(),
            "data": self.data,
        }


@dataclass
class TaskInfo:
    """Track state for a single crawl task"""

    task_id: str
    url: str
    status: TaskStatus
    created_at: datetime
    task: Optional[asyncio.Task] = None  # The asyncio.Task running the crawl
    progress_queue: asyncio.Queue = field(
        default_factory=asyncio.Queue
    )  # SSE message queue
    result_data_id: Optional[int] = None  # ID in CrawlData table after completion
    error: Optional[str] = None


class TaskManager:
    """
    Manages in-memory task tracking for async crawl operations.

    Thread-safe task management using asyncio.Lock.
    Tracks tasks by UUID and maintains progress queues for SSE streaming.
    """

    def __init__(self):
        self._tasks: Dict[str, TaskInfo] = {}  # task_id -> TaskInfo
        self._lock = asyncio.Lock()  # Protects _tasks dict

    async def create_task(self, url: str) -> str:
        """
        Create a new task and return its ID.

        Args:
            url: URL to be crawled

        Returns:
            task_id: UUID string
        """
        task_id = str(uuid.uuid4())

        async with self._lock:
            self._tasks[task_id] = TaskInfo(
                task_id=task_id, url=url, status=TaskStatus.PENDING, created_at=datetime.utcnow()
            )

        return task_id

    async def get_task(self, task_id: str) -> Optional[TaskInfo]:
        """
        Get task info by ID.

        Args:
            task_id: Task UUID

        Returns:
            TaskInfo if found, None otherwise
        """
        async with self._lock:
            return self._tasks.get(task_id)

    async def update_status(self, task_id: str, status: TaskStatus):
        """
        Update task status.

        Args:
            task_id: Task UUID
            status: New TaskStatus
        """
        async with self._lock:
            if task_id in self._tasks:
                self._tasks[task_id].status = status

    async def set_task_handle(self, task_id: str, task: asyncio.Task):
        """
        Store the asyncio.Task handle for cancellation support.

        Args:
            task_id: Task UUID
            task: asyncio.Task object
        """
        async with self._lock:
            if task_id in self._tasks:
                self._tasks[task_id].task = task

    async def cancel_task(self, task_id: str) -> bool:
        """
        Cancel a running task.

        Args:
            task_id: Task UUID

        Returns:
            True if task was cancelled, False if task not found or already completed
        """
        async with self._lock:
            task_info = self._tasks.get(task_id)
            if not task_info or task_info.status not in [
                TaskStatus.PENDING,
                TaskStatus.RUNNING,
            ]:
                return False

            # Cancel the asyncio task
            if task_info.task and not task_info.task.done():
                task_info.task.cancel()

            task_info.status = TaskStatus.CANCELLED

            # Push cancellation message to progress queue
            await task_info.progress_queue.put(
                ProgressMessage(type="error", message="Task cancelled by user")
            )

            return True

    async def send_progress(self, task_id: str, message: ProgressMessage):
        """
        Send progress update to SSE stream.

        Args:
            task_id: Task UUID
            message: ProgressMessage to send
        """
        async with self._lock:
            task_info = self._tasks.get(task_id)
            if task_info:
                await task_info.progress_queue.put(message)

    async def set_result(self, task_id: str, data_id: int):
        """
        Set the database ID of saved result.

        Args:
            task_id: Task UUID
            data_id: CrawlData table ID
        """
        async with self._lock:
            if task_id in self._tasks:
                self._tasks[task_id].result_data_id = data_id

    async def set_error(self, task_id: str, error: str):
        """
        Set error message for task.

        Args:
            task_id: Task UUID
            error: Error message string
        """
        async with self._lock:
            if task_id in self._tasks:
                self._tasks[task_id].error = error

    async def cleanup_old_tasks(self, max_age_hours: int = 24):
        """
        Remove completed/failed tasks older than max_age_hours.

        Args:
            max_age_hours: Maximum age in hours for completed tasks
        """
        cutoff = datetime.utcnow() - timedelta(hours=max_age_hours)

        async with self._lock:
            to_remove = [
                task_id
                for task_id, info in self._tasks.items()
                if info.status
                in [TaskStatus.COMPLETED, TaskStatus.FAILED, TaskStatus.CANCELLED]
                and info.created_at < cutoff
            ]

            for task_id in to_remove:
                del self._tasks[task_id]


# Global singleton instance
task_manager = TaskManager()
