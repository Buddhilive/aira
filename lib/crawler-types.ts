// --- Crawl Types ---

export interface CrawlStartResponse {
  task_id: string;
  message: string;
  stream_url: string;
}

export interface CrawlTaskStatus {
  task_id: string;
  url: string;
  status: "pending" | "running" | "completed" | "failed" | "cancelled";
  created_at: string;
  result_data_id?: number;
  error?: string;
}

export interface CrawlMetadata {
  title: string;
  description: string;
  links_count: number;
  images_count: number;
  status_code: number;
}

export interface CrawledDataItem {
  id: number;
  url: string;
  markdown?: string;
  crawl_metadata: CrawlMetadata;
  created_at: string;
}

export interface CrawledDataListResponse {
  total: number;
  data: CrawledDataItem[];
}

// --- SSE Event Types ---

export interface SSEEvent {
  type: "connected" | "status" | "progress" | "complete" | "error" | "disconnected";
  message: string;
  timestamp: string;
  data?: Record<string, unknown>;
}

// --- Vector/Embedding Types ---

export interface EmbedStartResponse {
  task_id: string;
  data_id: number;
  message: string;
  stream_url: string;
}

export interface EmbeddingStatus {
  id: number;
  url: string;
  is_embedded: boolean;
  embedded_at: string | null;
  embedding_chunk_count: number | null;
  created_at: string;
}

export interface EmbeddingStats {
  total_embeddings: number;
  collection_name: string;
  persist_directory: string;
}

// --- Active Task Tracking (client state) ---

export interface ActiveTask {
  taskId: string;
  type: "crawl" | "embed";
  url: string;
  dataId?: number;
  status: "connecting" | "running" | "completed" | "failed" | "cancelled";
  messages: SSEEvent[];
}
