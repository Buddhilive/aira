"use client";

import { useState, useCallback, useRef, useEffect } from "react";
import { toast } from "sonner";
import {
  Upload,
  Database,
  Trash2,
  RefreshCw,
  FileArchive,
  CheckCircle2,
  XCircle,
  Loader2,
  HardDrive,
  AlertTriangle,
} from "lucide-react";

import { Button } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
  CardAction,
} from "@/components/ui/card";
import { Progress } from "@/components/ui/progress";
import { Badge } from "@/components/ui/badge";
import { Separator } from "@/components/ui/separator";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "@/components/ui/dialog";

import type {
  ChromaStats,
  ChromaSSEEvent,
  ChromaUploadResponse,
  ImportStatus,
} from "@/lib/chroma-types";

export default function EvidencePage() {
  // Stats
  const [stats, setStats] = useState<ChromaStats | null>(null);
  const [statsLoading, setStatsLoading] = useState(true);

  // Upload / import
  const [importStatus, setImportStatus] = useState<ImportStatus>("idle");
  const [progress, setProgress] = useState(0);
  const [progressMessage, setProgressMessage] = useState("");
  const [events, setEvents] = useState<ChromaSSEEvent[]>([]);
  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [isDragOver, setIsDragOver] = useState(false);

  // Delete
  const [deleteDialogOpen, setDeleteDialogOpen] = useState(false);
  const [deleteLoading, setDeleteLoading] = useState(false);

  // Refs
  const fileInputRef = useRef<HTMLInputElement>(null);
  const eventSourceRef = useRef<EventSource | null>(null);
  const eventsEndRef = useRef<HTMLDivElement>(null);

  // ── Fetch stats ──────────────────────────────────────────────

  const fetchStats = useCallback(async () => {
    setStatsLoading(true);
    try {
      const res = await fetch("/api/chroma/stats");
      if (res.ok) {
        const data: ChromaStats = await res.json();
        setStats(data);
      }
    } catch (e) {
      console.error("Failed to fetch stats:", e);
    } finally {
      setStatsLoading(false);
    }
  }, []);

  useEffect(() => {
    fetchStats();
  }, [fetchStats]);

  // Auto-scroll event log
  useEffect(() => {
    eventsEndRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [events]);

  // Cleanup EventSource on unmount
  useEffect(() => {
    return () => {
      eventSourceRef.current?.close();
    };
  }, []);

  // ── File selection ───────────────────────────────────────────

  const handleFileSelect = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const file = e.target.files?.[0];
      if (file) {
        if (!file.name.endsWith(".tar.gz") && !file.name.endsWith(".tgz")) {
          toast.error("Invalid file type", {
            description: "Please select a .tar.gz archive.",
          });
          return;
        }
        setSelectedFile(file);
        setEvents([]);
        setProgress(0);
        setProgressMessage("");
        setImportStatus("idle");
      }
    },
    []
  );

  // ── Drag & drop ──────────────────────────────────────────────

  const handleDragOver = useCallback((e: React.DragEvent) => {
    e.preventDefault();
    setIsDragOver(true);
  }, []);

  const handleDragLeave = useCallback((e: React.DragEvent) => {
    e.preventDefault();
    setIsDragOver(false);
  }, []);

  const handleDrop = useCallback((e: React.DragEvent) => {
    e.preventDefault();
    setIsDragOver(false);
    const file = e.dataTransfer.files?.[0];
    if (
      file &&
      (file.name.endsWith(".tar.gz") || file.name.endsWith(".tgz"))
    ) {
      setSelectedFile(file);
      setEvents([]);
      setProgress(0);
      setProgressMessage("");
      setImportStatus("idle");
    } else {
      toast.error("Invalid file type", {
        description: "Please drop a .tar.gz archive.",
      });
    }
  }, []);

  // ── Upload + SSE stream ──────────────────────────────────────

  const handleUpload = useCallback(async () => {
    if (!selectedFile) return;

    setImportStatus("uploading");
    setProgress(0);
    setEvents([]);
    setProgressMessage("Uploading file...");

    try {
      const formData = new FormData();
      formData.append("file", selectedFile);

      const res = await fetch("/api/chroma/upload", {
        method: "POST",
        body: formData,
      });

      if (!res.ok) {
        const err = await res.json();
        throw new Error(err.detail || "Upload failed");
      }

      const data: ChromaUploadResponse = await res.json();

      // Connect to SSE stream
      setImportStatus("importing");

      const eventSource = new EventSource(
        `/api/chroma/stream/${data.task_id}`
      );
      eventSourceRef.current = eventSource;

      eventSource.onmessage = (event) => {
        try {
          const parsed: ChromaSSEEvent = JSON.parse(event.data);
          setEvents((prev) => [...prev, parsed]);
          setProgressMessage(parsed.message);

          if (parsed.data?.percent !== undefined) {
            setProgress(parsed.data.percent);
          }

          if (parsed.type === "complete") {
            setImportStatus("completed");
            setProgress(100);
            eventSource.close();
            toast.success("Import completed", {
              description: "ChromaDB database imported successfully.",
            });
            fetchStats();
          } else if (parsed.type === "error") {
            setImportStatus("failed");
            eventSource.close();
            toast.error("Import failed", { description: parsed.message });
          }
        } catch {
          // Ignore parse errors (keepalive comments)
        }
      };

      eventSource.onerror = () => {
        setImportStatus("failed");
        setProgressMessage("Connection to server lost");
        toast.error("Connection lost", {
          description: "Lost connection to the import progress stream.",
        });
        eventSource.close();
      };
    } catch (e) {
      setImportStatus("failed");
      const msg = e instanceof Error ? e.message : "Upload failed";
      setProgressMessage(msg);
      toast.error("Upload failed", { description: msg });
    }
  }, [selectedFile, fetchStats]);

  // ── Delete ───────────────────────────────────────────────────

  const handleDelete = useCallback(async () => {
    setDeleteLoading(true);
    try {
      const res = await fetch("/api/chroma/data", { method: "DELETE" });
      if (res.ok) {
        const data = await res.json();
        toast.success("Database cleared", { description: data.message });
        setDeleteDialogOpen(false);
        fetchStats();
        setSelectedFile(null);
        setImportStatus("idle");
        setEvents([]);
        setProgress(0);
        setProgressMessage("");
      } else {
        const err = await res.json();
        toast.error("Delete failed", {
          description: err.detail || "Failed to clear database.",
        });
      }
    } catch (e) {
      const msg = e instanceof Error ? e.message : "Delete failed";
      toast.error("Delete failed", { description: msg });
    } finally {
      setDeleteLoading(false);
    }
  }, [fetchStats]);

  // ── Helpers ──────────────────────────────────────────────────

  const formatFileSize = (bytes: number) => {
    if (bytes >= 1024 * 1024 * 1024) {
      return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`;
    }
    if (bytes >= 1024 * 1024) {
      return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
    }
    return `${(bytes / 1024).toFixed(0)} KB`;
  };

  const isImporting = importStatus === "uploading" || importStatus === "importing";

  // ── Render ───────────────────────────────────────────────────

  return (
    <div className="flex flex-1 flex-col gap-6 p-4 pt-0 max-w-4xl">
      {/* Page title */}
      <div>
        <h1 className="text-2xl font-bold tracking-tight">
          Evidence Database
        </h1>
        <p className="text-muted-foreground text-sm">
          Manage the PubMed medical evidence vector database
        </p>
      </div>

      {/* ── Database Status Card ────────────────────────────── */}
      <Card>
        <CardHeader>
          <div className="flex items-center gap-2">
            <Database className="size-5 text-muted-foreground" />
            <CardTitle>Database Status</CardTitle>
          </div>
          <CardDescription>Current ChromaDB statistics</CardDescription>
          <CardAction>
            <Button
              variant="ghost"
              size="icon-sm"
              onClick={fetchStats}
              disabled={statsLoading}
            >
              <RefreshCw
                className={`size-4 ${statsLoading ? "animate-spin" : ""}`}
              />
            </Button>
          </CardAction>
        </CardHeader>
        <CardContent>
          {statsLoading && !stats ? (
            <div className="flex items-center gap-2 text-sm text-muted-foreground">
              <Loader2 className="size-4 animate-spin" />
              Loading statistics...
            </div>
          ) : stats ? (
            <div className="space-y-4">
              {/* Status badge */}
              <div className="flex items-center gap-2">
                {stats.has_data ? (
                  <Badge variant="default">Active</Badge>
                ) : (
                  <Badge variant="secondary">No Data</Badge>
                )}
                {stats.error && (
                  <Badge variant="destructive">Error</Badge>
                )}
              </div>

              {stats.has_data && stats.collections.length > 0 ? (
                <div className="grid gap-3 sm:grid-cols-3">
                  <div className="rounded-lg border p-3">
                    <div className="text-xs text-muted-foreground">
                      Documents
                    </div>
                    <div className="text-2xl font-bold">
                      {stats.total_documents.toLocaleString()}
                    </div>
                  </div>
                  <div className="rounded-lg border p-3">
                    <div className="text-xs text-muted-foreground">
                      Disk Size
                    </div>
                    <div className="text-2xl font-bold flex items-center gap-1">
                      <HardDrive className="size-4 text-muted-foreground" />
                      {stats.disk_size_mb >= 1024
                        ? `${(stats.disk_size_mb / 1024).toFixed(2)} GB`
                        : `${stats.disk_size_mb} MB`}
                    </div>
                  </div>
                  <div className="rounded-lg border p-3">
                    <div className="text-xs text-muted-foreground">
                      Collection
                    </div>
                    <div className="text-sm font-mono font-medium truncate">
                      {stats.collections[0].name}
                    </div>
                  </div>
                </div>
              ) : (
                <p className="text-sm text-muted-foreground">
                  No evidence data loaded. Upload a ChromaDB archive to get
                  started.
                </p>
              )}

              {/* Collection metadata */}
              {stats.collections.length > 0 &&
                stats.collections[0].metadata &&
                Object.keys(stats.collections[0].metadata).length > 0 && (
                  <div className="space-y-2">
                    <div className="text-xs font-medium text-muted-foreground uppercase tracking-wider">
                      Collection Metadata
                    </div>
                    <div className="grid gap-1 text-xs">
                      {Object.entries(stats.collections[0].metadata)
                        .filter(
                          ([key]) =>
                            !key.startsWith("hnsw:") &&
                            key !== "description"
                        )
                        .map(([key, value]) => (
                          <div
                            key={key}
                            className="flex items-center gap-2 text-muted-foreground"
                          >
                            <span className="font-medium min-w-32">{key}:</span>
                            <span className="truncate">{String(value)}</span>
                          </div>
                        ))}
                    </div>
                  </div>
                )}
            </div>
          ) : (
            <p className="text-sm text-muted-foreground">
              Unable to load statistics.
            </p>
          )}
        </CardContent>
      </Card>

      {/* ── Import Database Card ────────────────────────────── */}
      <Card>
        <CardHeader>
          <div className="flex items-center gap-2">
            <Upload className="size-5 text-muted-foreground" />
            <CardTitle>Import Database</CardTitle>
          </div>
          <CardDescription>
            Upload a PubMed ChromaDB archive (.tar.gz) generated by the
            pipeline
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          {/* Drop zone */}
          <div
            onDragOver={handleDragOver}
            onDragLeave={handleDragLeave}
            onDrop={handleDrop}
            onClick={() => !isImporting && fileInputRef.current?.click()}
            className={`
              relative flex flex-col items-center justify-center gap-2 rounded-lg border-2 border-dashed p-8
              transition-colors cursor-pointer
              ${isDragOver ? "border-primary bg-primary/5" : "border-muted-foreground/25 hover:border-muted-foreground/50"}
              ${isImporting ? "pointer-events-none opacity-60" : ""}
            `}
          >
            <FileArchive className="size-10 text-muted-foreground" />
            <div className="text-center">
              <p className="text-sm font-medium">
                {isDragOver
                  ? "Drop your archive here"
                  : "Click to select or drag and drop"}
              </p>
              <p className="text-xs text-muted-foreground mt-1">
                Supports .tar.gz archives up to 5 GB
              </p>
            </div>
            <input
              ref={fileInputRef}
              type="file"
              accept=".tar.gz,.tgz"
              onChange={handleFileSelect}
              className="hidden"
            />
          </div>

          {/* Selected file info */}
          {selectedFile && (
            <div className="flex items-center gap-3 rounded-lg border p-3">
              <FileArchive className="size-5 text-muted-foreground shrink-0" />
              <div className="flex-1 min-w-0">
                <p className="text-sm font-medium truncate">
                  {selectedFile.name}
                </p>
                <p className="text-xs text-muted-foreground">
                  {formatFileSize(selectedFile.size)}
                </p>
              </div>
              {!isImporting && (
                <Button
                  variant="ghost"
                  size="icon-sm"
                  onClick={(e) => {
                    e.stopPropagation();
                    setSelectedFile(null);
                    setImportStatus("idle");
                    setEvents([]);
                    setProgress(0);
                    setProgressMessage("");
                    if (fileInputRef.current) fileInputRef.current.value = "";
                  }}
                >
                  <XCircle className="size-4" />
                </Button>
              )}
            </div>
          )}

          {/* Upload button */}
          {selectedFile && importStatus === "idle" && (
            <Button onClick={handleUpload} className="w-full">
              <Upload className="size-4 mr-2" />
              Upload & Import
            </Button>
          )}

          {/* Progress section */}
          {isImporting && (
            <div className="space-y-2">
              <div className="flex items-center gap-2 text-sm">
                <Loader2 className="size-4 animate-spin" />
                <span>{progressMessage}</span>
              </div>
              <Progress value={progress} />
              <p className="text-xs text-muted-foreground text-right">
                {progress}%
              </p>
            </div>
          )}

          {/* Completed state */}
          {importStatus === "completed" && (
            <div className="flex items-center gap-2 rounded-lg border border-green-500/20 bg-green-500/5 p-3 text-sm text-green-700 dark:text-green-400">
              <CheckCircle2 className="size-5 shrink-0" />
              <span>{progressMessage}</span>
            </div>
          )}

          {/* Failed state */}
          {importStatus === "failed" && (
            <div className="flex items-center gap-2 rounded-lg border border-destructive/20 bg-destructive/5 p-3 text-sm text-destructive">
              <AlertTriangle className="size-5 shrink-0" />
              <span>{progressMessage}</span>
            </div>
          )}

          {/* Event log */}
          {events.length > 0 && (
            <div className="space-y-1">
              <p className="text-xs font-medium text-muted-foreground uppercase tracking-wider">
                Import Log
              </p>
              <div className="max-h-48 overflow-y-auto rounded-lg border bg-muted/30 p-3 space-y-1">
                {events
                  .filter((e) => e.type !== "connected" && e.type !== "disconnected")
                  .map((event, i) => (
                    <div
                      key={i}
                      className="flex items-start gap-2 text-xs font-mono"
                    >
                      {event.type === "complete" ? (
                        <CheckCircle2 className="size-3 text-green-500 mt-0.5 shrink-0" />
                      ) : event.type === "error" ? (
                        <XCircle className="size-3 text-destructive mt-0.5 shrink-0" />
                      ) : (
                        <Loader2 className="size-3 text-muted-foreground mt-0.5 shrink-0" />
                      )}
                      <span className="text-muted-foreground">
                        {event.message}
                      </span>
                    </div>
                  ))}
                <div ref={eventsEndRef} />
              </div>
            </div>
          )}
        </CardContent>
      </Card>

      {/* ── Danger Zone Card ────────────────────────────────── */}
      <Card className="border-destructive/30">
        <CardHeader>
          <div className="flex items-center gap-2">
            <Trash2 className="size-5 text-destructive" />
            <CardTitle className="text-destructive">Danger Zone</CardTitle>
          </div>
          <CardDescription>
            Irreversible actions that affect the evidence database
          </CardDescription>
        </CardHeader>
        <CardContent>
          <div className="flex items-center justify-between rounded-lg border border-destructive/20 p-4">
            <div>
              <p className="text-sm font-medium">Clear Database</p>
              <p className="text-xs text-muted-foreground">
                Remove all medical evidence data from ChromaDB
              </p>
            </div>
            <Dialog
              open={deleteDialogOpen}
              onOpenChange={setDeleteDialogOpen}
            >
              <DialogTrigger asChild>
                <Button
                  variant="destructive"
                  size="sm"
                  disabled={isImporting || !stats?.has_data}
                >
                  <Trash2 className="size-4 mr-2" />
                  Clear
                </Button>
              </DialogTrigger>
              <DialogContent>
                <DialogHeader>
                  <DialogTitle>Clear Evidence Database</DialogTitle>
                  <DialogDescription>
                    This will permanently delete all medical evidence data (
                    {stats?.total_documents.toLocaleString() || 0} documents)
                    from the vector database. This action cannot be undone.
                  </DialogDescription>
                </DialogHeader>
                <DialogFooter>
                  <Button
                    variant="outline"
                    onClick={() => setDeleteDialogOpen(false)}
                    disabled={deleteLoading}
                  >
                    Cancel
                  </Button>
                  <Button
                    variant="destructive"
                    onClick={handleDelete}
                    disabled={deleteLoading}
                  >
                    {deleteLoading ? (
                      <>
                        <Loader2 className="size-4 mr-2 animate-spin" />
                        Clearing...
                      </>
                    ) : (
                      <>
                        <Trash2 className="size-4 mr-2" />
                        Clear All Data
                      </>
                    )}
                  </Button>
                </DialogFooter>
              </DialogContent>
            </Dialog>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
