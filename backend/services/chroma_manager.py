"""
ChromaDB lifecycle manager for archive import/replace operations.

Manages the PersistentClient lifecycle, handles .tar.gz archive validation,
extraction, database replacement with backup/rollback, and collection stats.
"""

import asyncio
import gc
import shutil
import tarfile
import time
from pathlib import Path
from typing import Optional, Any

import chromadb
from chromadb.config import Settings

from services.task_manager import task_manager, ProgressMessage, TaskStatus

EXPECTED_COLLECTION = "pubmed_medical_corpus"
CHROMA_DATA_DIR = Path("./chroma_data")


class ChromaManager:
    """
    Manages ChromaDB client lifecycle and archive import operations.

    The PersistentClient holds SQLite file locks. On Windows these are
    mandatory locks, so the client must be fully released (del + gc)
    before any file replacement can happen.
    """

    def __init__(self, persist_dir: Path = CHROMA_DATA_DIR):
        self.persist_dir = persist_dir
        self._client: Optional[chromadb.ClientAPI] = None
        self._lock = asyncio.Lock()
        self._upload_in_progress = False

    # ── Client lifecycle ──────────────────────────────────────────

    def _init_client(self) -> chromadb.ClientAPI:
        self.persist_dir.mkdir(parents=True, exist_ok=True)
        self._client = chromadb.PersistentClient(
            path=str(self.persist_dir),
            settings=Settings(
                anonymized_telemetry=False,
                allow_reset=True,
            ),
        )
        return self._client

    @property
    def client(self) -> chromadb.ClientAPI:
        if self._client is None:
            self._init_client()
        return self._client

    def _close_client(self):
        """Release ChromaDB client and SQLite file locks."""
        if self._client is not None:
            try:
                # Force close internal connections before deleting
                self._client.clear_system_cache()
            except Exception:
                pass
            del self._client
            self._client = None
            # Multiple GC rounds + delay for Windows mandatory file locks
            for _ in range(3):
                gc.collect()
                time.sleep(0.3)

    def shutdown(self):
        self._close_client()

    # ── Stats ─────────────────────────────────────────────────────

    def get_stats(self) -> dict[str, Any]:
        try:
            collections = self.client.list_collections()
            stats: dict[str, Any] = {
                "persist_directory": str(self.persist_dir),
                "collections": [],
                "total_documents": 0,
                "has_data": False,
                "disk_size_mb": self._get_disk_size_mb(),
            }

            for col in collections:
                # ChromaDB 1.x: list_collections() returns Collection objects
                if isinstance(col, str):
                    collection = self.client.get_collection(col)
                    col_name = col
                else:
                    collection = col
                    col_name = col.name
                count = collection.count()
                metadata = collection.metadata or {}
                stats["collections"].append({
                    "name": col_name,
                    "count": count,
                    "metadata": metadata,
                })
                stats["total_documents"] += count

            stats["has_data"] = stats["total_documents"] > 0
            return stats

        except Exception as e:
            return {
                "persist_directory": str(self.persist_dir),
                "collections": [],
                "total_documents": 0,
                "has_data": False,
                "disk_size_mb": self._get_disk_size_mb(),
                "error": str(e),
            }

    def _get_disk_size_mb(self) -> float:
        if not self.persist_dir.exists():
            return 0.0
        total = sum(
            f.stat().st_size for f in self.persist_dir.rglob("*") if f.is_file()
        )
        return round(total / (1024 * 1024), 2)

    # ── Clear ─────────────────────────────────────────────────────

    async def clear_data(self):
        """Delete all ChromaDB data and reinitialize empty."""
        async with self._lock:
            # Use reset() to clear data through the API (avoids file lock issues)
            try:
                self.client.reset()
            except Exception:
                # If reset fails, try the file-based approach
                self._close_client()
                self._rmtree_with_retry(self.persist_dir)
                self.persist_dir.mkdir(parents=True, exist_ok=True)
                self._init_client()

    # ── Archive import ────────────────────────────────────────────

    async def import_archive(self, task_id: str, file_path: Path):
        """
        Background task: validate → extract → close client → backup →
        swap directories → reinit → validate collection.

        Rolls back to backup on failure at any step after backup creation.
        """
        async with self._lock:
            self._upload_in_progress = True
            backup_dir = self.persist_dir.parent / "chroma_data.bak"
            temp_dir = self.persist_dir.parent / "chroma_import_temp"
            has_backup = False

            try:
                await task_manager.update_status(task_id, TaskStatus.RUNNING)

                # Step 1: Validate archive
                await task_manager.send_progress(task_id, ProgressMessage(
                    type="progress",
                    message="Validating archive...",
                    data={"step": 1, "total_steps": 6, "percent": 5},
                ))

                self._validate_archive(file_path)

                await task_manager.send_progress(task_id, ProgressMessage(
                    type="progress",
                    message="Archive validated successfully",
                    data={"step": 1, "total_steps": 6, "percent": 15},
                ))

                # Step 2: Extract archive
                await task_manager.send_progress(task_id, ProgressMessage(
                    type="progress",
                    message="Extracting archive...",
                    data={"step": 2, "total_steps": 6, "percent": 20},
                ))

                if temp_dir.exists():
                    shutil.rmtree(temp_dir)
                temp_dir.mkdir(parents=True)

                await asyncio.to_thread(self._extract_archive, file_path, temp_dir)

                # Locate the chromadb directory inside extracted content
                extracted_chroma = temp_dir / "chromadb"
                if not extracted_chroma.exists():
                    raise ValueError(
                        "Extracted archive missing 'chromadb/' directory"
                    )

                await task_manager.send_progress(task_id, ProgressMessage(
                    type="progress",
                    message="Archive extracted",
                    data={"step": 2, "total_steps": 6, "percent": 50},
                ))

                # Step 3: Close ChromaDB client
                await task_manager.send_progress(task_id, ProgressMessage(
                    type="progress",
                    message="Closing ChromaDB client...",
                    data={"step": 3, "total_steps": 6, "percent": 55},
                ))

                self._close_client()

                # Step 4: Backup existing data
                if self.persist_dir.exists():
                    await task_manager.send_progress(task_id, ProgressMessage(
                        type="progress",
                        message="Backing up existing data...",
                        data={"step": 4, "total_steps": 6, "percent": 60},
                    ))
                    if backup_dir.exists():
                        shutil.rmtree(backup_dir)
                    shutil.copytree(self.persist_dir, backup_dir)
                    self._rmtree_with_retry(self.persist_dir)
                    has_backup = True

                # Step 5: Move extracted data into place
                await task_manager.send_progress(task_id, ProgressMessage(
                    type="progress",
                    message="Installing new database...",
                    data={"step": 5, "total_steps": 6, "percent": 70},
                ))

                try:
                    shutil.copytree(extracted_chroma, self.persist_dir)
                except Exception as e:
                    if has_backup and backup_dir.exists():
                        shutil.copytree(backup_dir, self.persist_dir)
                    raise ValueError(f"Failed to install database: {e}")

                # Step 6: Reinitialize and validate
                await task_manager.send_progress(task_id, ProgressMessage(
                    type="progress",
                    message="Initializing new database...",
                    data={"step": 6, "total_steps": 6, "percent": 85},
                ))

                try:
                    self._init_client()
                    stats = self.get_stats()

                    collection_names = [c["name"] for c in stats["collections"]]
                    if EXPECTED_COLLECTION not in collection_names:
                        raise ValueError(
                            f"Expected collection '{EXPECTED_COLLECTION}' "
                            f"not found. Available: {collection_names}"
                        )
                except Exception as e:
                    self._close_client()
                    self._rmtree_with_retry(self.persist_dir)
                    if has_backup and backup_dir.exists():
                        shutil.copytree(backup_dir, self.persist_dir)
                        self._init_client()
                    raise ValueError(f"Database validation failed: {e}")

                # Cleanup
                shutil.rmtree(temp_dir, ignore_errors=True)
                if has_backup:
                    shutil.rmtree(backup_dir, ignore_errors=True)
                file_path.unlink(missing_ok=True)

                # Report success
                await task_manager.update_status(task_id, TaskStatus.COMPLETED)
                await task_manager.send_progress(task_id, ProgressMessage(
                    type="complete",
                    message="ChromaDB import completed successfully",
                    data={"stats": stats, "percent": 100},
                ))

            except asyncio.CancelledError:
                await task_manager.update_status(task_id, TaskStatus.CANCELLED)
                await task_manager.send_progress(task_id, ProgressMessage(
                    type="error", message="Import cancelled",
                ))
                raise

            except Exception as e:
                error_msg = str(e)
                await task_manager.set_error(task_id, error_msg)
                await task_manager.update_status(task_id, TaskStatus.FAILED)
                await task_manager.send_progress(task_id, ProgressMessage(
                    type="error", message=f"Import failed: {error_msg}",
                ))
                # Cleanup temp dir on failure
                shutil.rmtree(temp_dir, ignore_errors=True)

            finally:
                self._upload_in_progress = False

    def _validate_archive(self, file_path: Path):
        """Validate .tar.gz archive structure and security."""
        if not tarfile.is_tarfile(str(file_path)):
            raise ValueError("File is not a valid tar.gz archive")

        with tarfile.open(str(file_path), "r:gz") as tar:
            members = tar.getnames()

            has_chromadb_dir = any(
                m.startswith("chromadb/") or m == "chromadb" for m in members
            )
            has_sqlite = any("chroma.sqlite3" in m for m in members)

            if not has_chromadb_dir:
                raise ValueError(
                    "Archive does not contain a 'chromadb/' directory. "
                    "Expected archive structure: chromadb/chroma.sqlite3"
                )
            if not has_sqlite:
                raise ValueError(
                    "Archive does not contain chroma.sqlite3 database"
                )

            # Security: check for path traversal
            for member in tar.getmembers():
                member_path = Path(member.name)
                if member_path.is_absolute() or ".." in member_path.parts:
                    raise ValueError(
                        f"Archive contains unsafe path: {member.name}"
                    )

    @staticmethod
    def _rmtree_with_retry(path: Path, max_retries: int = 5):
        """Remove directory tree with retries for Windows file lock release."""
        for attempt in range(max_retries):
            try:
                if path.exists():
                    shutil.rmtree(path)
                return
            except PermissionError:
                if attempt < max_retries - 1:
                    gc.collect()
                    time.sleep(1.0 * (attempt + 1))
                else:
                    raise

    def _extract_archive(self, file_path: Path, dest_dir: Path):
        """Synchronous extraction (called via asyncio.to_thread)."""
        with tarfile.open(str(file_path), "r:gz") as tar:
            tar.extractall(path=str(dest_dir), filter="data")


# Global singleton
chroma_manager = ChromaManager()
