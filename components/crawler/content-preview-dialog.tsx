"use client";

import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Skeleton } from "@/components/ui/skeleton";
import type { CrawledDataItem } from "@/lib/crawler-types";

interface ContentPreviewDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  data: CrawledDataItem | null;
  isLoading: boolean;
}

export function ContentPreviewDialog({
  open,
  onOpenChange,
  data,
  isLoading,
}: ContentPreviewDialogProps) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-3xl max-h-[80vh] flex flex-col">
        <DialogHeader>
          <DialogTitle>
            {data?.crawl_metadata?.title || "Content Preview"}
          </DialogTitle>
          <DialogDescription className="truncate">
            {data?.url}
          </DialogDescription>
        </DialogHeader>

        {isLoading ? (
          <div className="flex flex-col gap-2 py-4">
            <Skeleton className="h-4 w-full" />
            <Skeleton className="h-4 w-3/4" />
            <Skeleton className="h-4 w-5/6" />
            <Skeleton className="h-4 w-2/3" />
          </div>
        ) : (
          <ScrollArea className="flex-1 max-h-[60vh]">
            <pre className="whitespace-pre-wrap text-sm leading-relaxed p-4 rounded-md bg-muted/50">
              {data?.markdown || "No content available"}
            </pre>
          </ScrollArea>
        )}

        <DialogFooter showCloseButton />
      </DialogContent>
    </Dialog>
  );
}
