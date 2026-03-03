"use client";

import {
  EyeIcon,
  LinkIcon,
  ImageIcon,
  RefreshCwIcon,
  Trash2Icon,
  SparklesIcon,
  CheckCircle2Icon,
} from "lucide-react";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Skeleton } from "@/components/ui/skeleton";
import { Separator } from "@/components/ui/separator";
import type { CrawledDataItem, EmbeddingStatus } from "@/lib/crawler-types";

interface CrawledDataTableProps {
  data: CrawledDataItem[];
  embeddingStatuses: Map<number, EmbeddingStatus>;
  isLoading: boolean;
  onView: (dataId: number) => void;
  onEmbed: (dataId: number, url: string) => void;
  onDelete: (dataId: number) => void;
  onRefresh: () => void;
}

function formatDate(dateString: string) {
  return new Date(dateString).toLocaleDateString("en-US", {
    month: "short",
    day: "numeric",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  });
}

export function CrawledDataTable({
  data,
  embeddingStatuses,
  isLoading,
  onView,
  onEmbed,
  onDelete,
  onRefresh,
}: CrawledDataTableProps) {
  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-base">Crawled Data</CardTitle>
        <CardAction>
          <Button variant="outline" size="sm" onClick={onRefresh} disabled={isLoading}>
            <RefreshCwIcon className="size-4" />
            Refresh
          </Button>
        </CardAction>
      </CardHeader>
      <CardContent>
        {isLoading ? (
          <div className="flex flex-col gap-4">
            {[1, 2, 3].map((i) => (
              <div key={i} className="flex flex-col gap-2">
                <Skeleton className="h-5 w-3/4" />
                <Skeleton className="h-4 w-1/2" />
                <Skeleton className="h-4 w-1/4" />
              </div>
            ))}
          </div>
        ) : data.length === 0 ? (
          <p className="text-muted-foreground text-sm text-center py-8">
            No crawled data yet. Enter a URL above to start crawling.
          </p>
        ) : (
          <div className="flex flex-col gap-3">
            {data.map((item, index) => {
              const embedStatus = embeddingStatuses.get(item.id);
              const isEmbedded = embedStatus?.is_embedded ?? false;

              return (
                <div key={item.id}>
                  {index > 0 && <Separator className="mb-3" />}
                  <div className="flex flex-col gap-2">
                    {/* Title & URL */}
                    <div className="flex items-start justify-between gap-4">
                      <div className="flex-1 min-w-0">
                        <p className="font-medium text-sm truncate">
                          {item.crawl_metadata?.title || "Untitled"}
                        </p>
                        <p className="text-xs text-muted-foreground font-mono truncate">
                          {item.url}
                        </p>
                      </div>
                      <span className="text-xs text-muted-foreground shrink-0">
                        {formatDate(item.created_at)}
                      </span>
                    </div>

                    {/* Metadata badges */}
                    <div className="flex flex-wrap items-center gap-2">
                      {item.crawl_metadata && (
                        <>
                          <Badge variant="outline" className="text-xs gap-1">
                            <LinkIcon className="size-3" />
                            {item.crawl_metadata.links_count} links
                          </Badge>
                          <Badge variant="outline" className="text-xs gap-1">
                            <ImageIcon className="size-3" />
                            {item.crawl_metadata.images_count} images
                          </Badge>
                          <Badge variant="secondary" className="text-xs">
                            HTTP {item.crawl_metadata.status_code}
                          </Badge>
                        </>
                      )}
                      {isEmbedded ? (
                        <Badge className="text-xs gap-1 bg-green-600">
                          <CheckCircle2Icon className="size-3" />
                          Embedded ({embedStatus?.embedding_chunk_count} chunks)
                        </Badge>
                      ) : (
                        <Badge variant="outline" className="text-xs">
                          Not Embedded
                        </Badge>
                      )}
                    </div>

                    {/* Action buttons */}
                    <div className="flex items-center gap-2">
                      <Button
                        variant="outline"
                        size="sm"
                        onClick={() => onView(item.id)}
                      >
                        <EyeIcon className="size-3.5" />
                        View
                      </Button>
                      <Button
                        variant="secondary"
                        size="sm"
                        onClick={() => onEmbed(item.id, item.url)}
                        disabled={isEmbedded}
                      >
                        <SparklesIcon className="size-3.5" />
                        {isEmbedded ? "Embedded" : "Embed"}
                      </Button>
                      <Button
                        variant="ghost"
                        size="sm"
                        onClick={() => onDelete(item.id)}
                        className="text-destructive hover:text-destructive"
                      >
                        <Trash2Icon className="size-3.5" />
                        Delete
                      </Button>
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </CardContent>
    </Card>
  );
}
