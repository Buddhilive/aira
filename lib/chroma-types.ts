export interface ChromaUploadResponse {
  task_id: string;
  message: string;
  stream_url: string;
  filename: string;
}

export interface CollectionInfo {
  name: string;
  count: number;
  metadata: Record<string, string>;
}

export interface ChromaStats {
  persist_directory: string;
  collections: CollectionInfo[];
  total_documents: number;
  has_data: boolean;
  disk_size_mb: number;
  error?: string;
}

export interface ChromaDeleteResponse {
  message: string;
  previous_documents: number;
}

export interface ChromaSSEEvent {
  type: "connected" | "progress" | "complete" | "error" | "disconnected";
  message: string;
  timestamp?: string;
  data?: {
    step?: number;
    total_steps?: number;
    percent?: number;
    filename?: string;
    size_mb?: number;
    stats?: ChromaStats;
    [key: string]: unknown;
  };
}

export type ImportStatus =
  | "idle"
  | "uploading"
  | "importing"
  | "completed"
  | "failed";
