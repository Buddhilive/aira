"use client";

import { useState, type FormEvent } from "react";
import { GlobeIcon } from "lucide-react";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";
import { Spinner } from "@/components/ui/spinner";

interface CrawlUrlFormProps {
  onSubmit: (url: string) => void;
  isSubmitting: boolean;
}

export function CrawlUrlForm({ onSubmit, isSubmitting }: CrawlUrlFormProps) {
  const [url, setUrl] = useState("");

  function handleSubmit(e: FormEvent) {
    e.preventDefault();
    const trimmed = url.trim();
    if (!trimmed) return;
    onSubmit(trimmed);
    setUrl("");
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <GlobeIcon className="size-4" />
          Crawl URL
        </CardTitle>
      </CardHeader>
      <CardContent>
        <form onSubmit={handleSubmit} className="flex gap-2">
          <Input
            type="url"
            placeholder="https://example.com"
            value={url}
            onChange={(e) => setUrl(e.target.value)}
            required
            disabled={isSubmitting}
            className="flex-1"
          />
          <Button type="submit" disabled={isSubmitting || !url.trim()}>
            {isSubmitting ? <Spinner className="mr-2" /> : null}
            Crawl
          </Button>
        </form>
      </CardContent>
    </Card>
  );
}
