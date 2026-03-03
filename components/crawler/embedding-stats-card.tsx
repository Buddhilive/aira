"use client";

import { DatabaseIcon } from "lucide-react";
import { Card, CardContent } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import type { EmbeddingStats } from "@/lib/crawler-types";

interface EmbeddingStatsCardProps {
  stats: EmbeddingStats | null;
  isLoading: boolean;
}

export function EmbeddingStatsCard({ stats, isLoading }: EmbeddingStatsCardProps) {
  if (isLoading) {
    return (
      <Card className="py-4">
        <CardContent className="flex items-center gap-6">
          <Skeleton className="h-5 w-40" />
          <Skeleton className="h-5 w-32" />
          <Skeleton className="h-5 w-48" />
        </CardContent>
      </Card>
    );
  }

  if (!stats) return null;

  return (
    <Card className="py-4">
      <CardContent className="flex flex-wrap items-center gap-6 text-sm">
        <div className="flex items-center gap-2">
          <DatabaseIcon className="size-4 text-muted-foreground" />
          <span className="text-muted-foreground">Total Embeddings:</span>
          <span className="font-semibold">{stats.total_embeddings}</span>
        </div>
        <div className="flex items-center gap-2">
          <span className="text-muted-foreground">Collection:</span>
          <span className="font-mono text-xs">{stats.collection_name}</span>
        </div>
        <div className="flex items-center gap-2">
          <span className="text-muted-foreground">Storage:</span>
          <span className="font-mono text-xs">{stats.persist_directory}</span>
        </div>
      </CardContent>
    </Card>
  );
}
