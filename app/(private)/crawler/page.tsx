"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { toast } from "sonner";
import { CrawlUrlForm } from "@/components/crawler/crawl-url-form";
import { CrawlProgressPanel } from "@/components/crawler/crawl-progress-panel";
import { CrawledDataTable } from "@/components/crawler/crawled-data-table";
import { ContentPreviewDialog } from "@/components/crawler/content-preview-dialog";
import { EmbeddingStatsCard } from "@/components/crawler/embedding-stats-card";
import type {
  ActiveTask,
  CrawledDataItem,
  CrawlStartResponse,
  EmbedStartResponse,
  EmbeddingStats,
  EmbeddingStatus,
  SSEEvent,
} from "@/lib/crawler-types";

const MAX_MESSAGES_PER_TASK = 50;

export default function CrawlerPage() {
  // Core data
  const [crawledData, setCrawledData] = useState<CrawledDataItem[]>([]);
  const [embeddingStats, setEmbeddingStats] = useState<EmbeddingStats | null>(null);
  const [embeddingStatuses, setEmbeddingStatuses] = useState<Map<number, EmbeddingStatus>>(new Map());

  // Active tasks
  const [activeTasks, setActiveTasks] = useState<ActiveTask[]>([]);

  // UI state
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [isLoading, setIsLoading] = useState(true);
  const [previewDataId, setPreviewDataId] = useState<number | null>(null);
  const [previewContent, setPreviewContent] = useState<CrawledDataItem | null>(null);

  // SSE cleanup refs
  const sseCleanupRefs = useRef<Map<string, () => void>>(new Map());

  // ---------- Data Fetching ----------

  const fetchCrawledData = useCallback(async () => {
    try {
      const res = await fetch("/api/crawl/data?skip=0&limit=50");
      if (!res.ok) throw new Error("Failed to fetch crawled data");
      const json = await res.json();
      setCrawledData(json.data);

      // Fetch embedding statuses for all items
      const statusMap = new Map<number, EmbeddingStatus>();
      const results = await Promise.allSettled(
        json.data.map(async (item: CrawledDataItem) => {
          const statusRes = await fetch(`/api/vector/data/${item.id}/status`);
          if (statusRes.ok) {
            const status = await statusRes.json();
            return { id: item.id, status };
          }
          return null;
        })
      );
      for (const result of results) {
        if (result.status === "fulfilled" && result.value) {
          statusMap.set(result.value.id, result.value.status);
        }
      }
      setEmbeddingStatuses(statusMap);
    } catch {
      toast.error("Failed to load crawled data");
    }
  }, []);

  const fetchEmbeddingStats = useCallback(async () => {
    try {
      const res = await fetch("/api/vector/stats");
      if (res.ok) {
        setEmbeddingStats(await res.json());
      }
    } catch {
      // Stats are non-critical
    }
  }, []);

  useEffect(() => {
    Promise.all([fetchCrawledData(), fetchEmbeddingStats()]).finally(() => {
      setIsLoading(false);
    });
  }, [fetchCrawledData, fetchEmbeddingStats]);

  // Cleanup SSE connections on unmount
  useEffect(() => {
    return () => {
      sseCleanupRefs.current.forEach((cleanup) => cleanup());
      sseCleanupRefs.current.clear();
    };
  }, []);

  // ---------- SSE Helper ----------

  function connectToSSE(
    url: string,
    taskId: string,
    onDone: () => void
  ) {
    const eventSource = new EventSource(url);

    eventSource.onmessage = (event) => {
      try {
        const parsed: SSEEvent = JSON.parse(event.data);

        setActiveTasks((prev) =>
          prev.map((t) => {
            if (t.taskId !== taskId) return t;
            const messages = [...t.messages, parsed].slice(-MAX_MESSAGES_PER_TASK);
            let status = t.status;
            if (parsed.type === "complete") status = "completed";
            else if (parsed.type === "error") status = "failed";
            else if (parsed.type !== "connected" && parsed.type !== "disconnected") status = "running";
            return { ...t, messages, status } as ActiveTask;
          })
        );

        if (parsed.type === "complete" || parsed.type === "error") {
          eventSource.close();
          sseCleanupRefs.current.delete(taskId);
          onDone();
        }
      } catch {
        // Ignore unparseable events
      }
    };

    eventSource.onerror = () => {
      eventSource.close();
      sseCleanupRefs.current.delete(taskId);
      setActiveTasks((prev) =>
        prev.map((t) =>
          t.taskId === taskId && t.status !== "completed"
            ? { ...t, status: "failed" as const }
            : t
        )
      );
      onDone();
    };

    const cleanup = () => eventSource.close();
    sseCleanupRefs.current.set(taskId, cleanup);
    return cleanup;
  }

  // ---------- Handlers ----------

  async function handleStartCrawl(url: string) {
    setIsSubmitting(true);
    try {
      const res = await fetch("/api/crawl", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ url }),
      });
      if (!res.ok) {
        const err = await res.json().catch(() => ({}));
        throw new Error(err.detail || "Failed to start crawl");
      }
      const data: CrawlStartResponse = await res.json();

      const newTask: ActiveTask = {
        taskId: data.task_id,
        type: "crawl",
        url,
        status: "connecting",
        messages: [],
      };
      setActiveTasks((prev) => [newTask, ...prev]);

      connectToSSE(`/api/crawl/${data.task_id}/stream`, data.task_id, () => {
        fetchCrawledData();
        fetchEmbeddingStats();
      });

      toast.success("Crawl started");
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "Failed to start crawl");
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleStartEmbed(dataId: number, url: string) {
    try {
      const res = await fetch(`/api/vector/embed/${dataId}`, { method: "POST" });
      if (!res.ok) {
        const err = await res.json().catch(() => ({}));
        throw new Error(err.detail || "Failed to start embedding");
      }
      const data: EmbedStartResponse = await res.json();

      const newTask: ActiveTask = {
        taskId: data.task_id,
        type: "embed",
        url,
        dataId,
        status: "connecting",
        messages: [],
      };
      setActiveTasks((prev) => [newTask, ...prev]);

      connectToSSE(`/api/vector/stream/${data.task_id}`, data.task_id, () => {
        fetchCrawledData();
        fetchEmbeddingStats();
      });

      toast.success("Embedding started");
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "Failed to start embedding");
    }
  }

  async function handleCancelTask(taskId: string, type: "crawl" | "embed") {
    try {
      const endpoint =
        type === "crawl" ? `/api/crawl/${taskId}` : `/api/vector/tasks/${taskId}`;
      await fetch(endpoint, { method: "DELETE" });

      // Close SSE
      const cleanup = sseCleanupRefs.current.get(taskId);
      if (cleanup) {
        cleanup();
        sseCleanupRefs.current.delete(taskId);
      }

      setActiveTasks((prev) =>
        prev.map((t) =>
          t.taskId === taskId ? { ...t, status: "cancelled" as const } : t
        )
      );

      toast.success("Task cancelled");
    } catch {
      toast.error("Failed to cancel task");
    }
  }

  async function handleDeleteData(dataId: number) {
    try {
      const res = await fetch(`/api/crawl/data/${dataId}`, { method: "DELETE" });
      if (!res.ok) throw new Error("Failed to delete");
      setCrawledData((prev) => prev.filter((d) => d.id !== dataId));
      setEmbeddingStatuses((prev) => {
        const next = new Map(prev);
        next.delete(dataId);
        return next;
      });
      toast.success("Data deleted");
    } catch {
      toast.error("Failed to delete data");
    }
  }

  async function handleViewContent(dataId: number) {
    setPreviewDataId(dataId);
    setPreviewContent(null);
    try {
      const res = await fetch(`/api/crawl/data/${dataId}`);
      if (!res.ok) throw new Error("Failed to load content");
      setPreviewContent(await res.json());
    } catch {
      toast.error("Failed to load content");
      setPreviewDataId(null);
    }
  }

  // ---------- Render ----------

  return (
    <div className="flex flex-1 flex-col gap-4 p-4 pt-0">
      <EmbeddingStatsCard stats={embeddingStats} isLoading={isLoading} />

      <div className="grid gap-4 md:grid-cols-2">
        <CrawlUrlForm onSubmit={handleStartCrawl} isSubmitting={isSubmitting} />
        <CrawlProgressPanel activeTasks={activeTasks} onCancel={handleCancelTask} />
      </div>

      <CrawledDataTable
        data={crawledData}
        embeddingStatuses={embeddingStatuses}
        isLoading={isLoading}
        onView={handleViewContent}
        onEmbed={handleStartEmbed}
        onDelete={handleDeleteData}
        onRefresh={fetchCrawledData}
      />

      <ContentPreviewDialog
        open={previewDataId !== null}
        onOpenChange={(open) => {
          if (!open) {
            setPreviewDataId(null);
            setPreviewContent(null);
          }
        }}
        data={previewContent}
        isLoading={previewDataId !== null && previewContent === null}
      />
    </div>
  );
}
