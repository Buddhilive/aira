"use client";

import {
  ActivityIcon,
  XIcon,
  CheckCircle2Icon,
  AlertCircleIcon,
  GlobeIcon,
  SparklesIcon,
} from "lucide-react";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Spinner } from "@/components/ui/spinner";
import type { ActiveTask } from "@/lib/crawler-types";

interface CrawlProgressPanelProps {
  activeTasks: ActiveTask[];
  onCancel: (taskId: string, type: "crawl" | "embed") => void;
}

function statusBadge(status: ActiveTask["status"]) {
  switch (status) {
    case "connecting":
      return <Badge variant="secondary"><Spinner className="size-3 mr-1" />Connecting</Badge>;
    case "running":
      return <Badge variant="default"><Spinner className="size-3 mr-1" />Running</Badge>;
    case "completed":
      return <Badge className="bg-green-600"><CheckCircle2Icon className="size-3 mr-1" />Completed</Badge>;
    case "failed":
      return <Badge variant="destructive"><AlertCircleIcon className="size-3 mr-1" />Failed</Badge>;
    case "cancelled":
      return <Badge variant="outline">Cancelled</Badge>;
  }
}

export function CrawlProgressPanel({ activeTasks, onCancel }: CrawlProgressPanelProps) {
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <ActivityIcon className="size-4" />
          Active Tasks
          {activeTasks.length > 0 && (
            <Badge variant="secondary" className="text-xs">{activeTasks.length}</Badge>
          )}
        </CardTitle>
      </CardHeader>
      <CardContent>
        {activeTasks.length === 0 ? (
          <p className="text-muted-foreground text-sm text-center py-4">
            No active tasks
          </p>
        ) : (
          <div className="flex flex-col gap-3">
            {activeTasks.map((task) => (
              <div
                key={task.taskId}
                className="rounded-lg border p-3 flex flex-col gap-2"
              >
                {/* Task header */}
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2 min-w-0">
                    {task.type === "crawl" ? (
                      <GlobeIcon className="size-3.5 shrink-0 text-muted-foreground" />
                    ) : (
                      <SparklesIcon className="size-3.5 shrink-0 text-muted-foreground" />
                    )}
                    <span className="text-xs font-mono truncate">{task.url}</span>
                  </div>
                  <div className="flex items-center gap-2 shrink-0">
                    {statusBadge(task.status)}
                    {(task.status === "connecting" || task.status === "running") && (
                      <Button
                        variant="ghost"
                        size="icon"
                        className="size-6"
                        onClick={() => onCancel(task.taskId, task.type)}
                      >
                        <XIcon className="size-3.5" />
                      </Button>
                    )}
                  </div>
                </div>

                {/* Progress messages */}
                {task.messages.length > 0 && (
                  <ScrollArea className="max-h-24">
                    <div className="flex flex-col gap-0.5">
                      {task.messages
                        .slice(-10)
                        .reverse()
                        .map((msg, i) => (
                          <p
                            key={i}
                            className={`text-xs ${
                              msg.type === "error"
                                ? "text-destructive"
                                : msg.type === "complete"
                                ? "text-green-600"
                                : "text-muted-foreground"
                            }`}
                          >
                            {msg.message}
                          </p>
                        ))}
                    </div>
                  </ScrollArea>
                )}
              </div>
            ))}
          </div>
        )}
      </CardContent>
    </Card>
  );
}
