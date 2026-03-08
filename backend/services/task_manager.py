"""
In-memory task manager for async background operations with SSE progress streaming.

Provides task lifecycle tracking (create, update, cancel) and an asyncio.Queue
per task for pushing progress events to SSE endpoints.
"""

import asyncio
import uuid
from dataclasses import dataclass, field
from datetime import datetime
from enum import Enum
from typing import Optional


class TaskStatus(Enum):
    PENDING = "pending"
    RUNNING = "running"
    COMPLETED = "completed"
    FAILED = "failed"
    CANCELLED = "cancelled"


@dataclass
class ProgressMessage:
    type: str  # "status", "progress", "complete", "error"
    message: str
    timestamp: datetime = field(default_factory=datetime.utcnow)
    data: Optional[dict] = None

    def to_dict(self) -> dict:
        result = {
            "type": self.type,
            "message": self.message,
            "timestamp": self.timestamp.isoformat(),
        }
        if self.data is not None:
            result["data"] = self.data
        return result


@dataclass
class TaskInfo:
    task_id: str
    label: str
    status: TaskStatus
    created_at: datetime
    task: Optional[asyncio.Task] = None
    progress_queue: asyncio.Queue = field(default_factory=asyncio.Queue)
    error: Optional[str] = None


class TaskManager:
    """Thread-safe in-memory task tracker with SSE progress queues."""

    def __init__(self):
        self._tasks: dict[str, TaskInfo] = {}
        self._lock = asyncio.Lock()

    async def create_task(self, label: str) -> str:
        task_id = str(uuid.uuid4())
        async with self._lock:
            self._tasks[task_id] = TaskInfo(
                task_id=task_id,
                label=label,
                status=TaskStatus.PENDING,
                created_at=datetime.utcnow(),
            )
        return task_id

    async def get_task(self, task_id: str) -> Optional[TaskInfo]:
        async with self._lock:
            return self._tasks.get(task_id)

    async def update_status(self, task_id: str, status: TaskStatus):
        async with self._lock:
            if task_id in self._tasks:
                self._tasks[task_id].status = status

    async def set_task_handle(self, task_id: str, task: asyncio.Task):
        async with self._lock:
            if task_id in self._tasks:
                self._tasks[task_id].task = task

    async def cancel_task(self, task_id: str) -> bool:
        async with self._lock:
            task_info = self._tasks.get(task_id)
            if not task_info:
                return False
            if task_info.status not in (TaskStatus.PENDING, TaskStatus.RUNNING):
                return False
            task_info.status = TaskStatus.CANCELLED
            if task_info.task and not task_info.task.done():
                task_info.task.cancel()
            return True

    async def send_progress(self, task_id: str, message: ProgressMessage):
        async with self._lock:
            task_info = self._tasks.get(task_id)
            if task_info:
                await task_info.progress_queue.put(message)

    async def set_error(self, task_id: str, error: str):
        async with self._lock:
            if task_id in self._tasks:
                self._tasks[task_id].error = error


# Global singleton
task_manager = TaskManager()
