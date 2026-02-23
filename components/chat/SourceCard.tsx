"use client";

import { useState } from "react";
import {
    ExternalLink,
    Copy,
    Check,
    BookOpen,
} from "lucide-react";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import {
    Tooltip,
    TooltipContent,
    TooltipTrigger,
} from "@/components/ui/tooltip";
import type { RetrievedSource } from "@/lib/types";

/** Color map for common medical journals */
const JOURNAL_COLORS: Record<string, string> = {
    "The Lancet": "bg-red-500/10 text-red-700 border-red-200",
    Lancet: "bg-red-500/10 text-red-700 border-red-200",
    NEJM: "bg-blue-600/10 text-blue-700 border-blue-200",
    "New England Journal of Medicine":
        "bg-blue-600/10 text-blue-700 border-blue-200",
    JAMA: "bg-purple-500/10 text-purple-700 border-purple-200",
    BMJ: "bg-green-600/10 text-green-700 border-green-200",
    "British Medical Journal":
        "bg-green-600/10 text-green-700 border-green-200",
    "Nature Medicine": "bg-orange-500/10 text-orange-700 border-orange-200",
    "Annals of Internal Medicine":
        "bg-teal/10 text-teal-dark border-teal/20",
    DEFAULT: "bg-navy/5 text-navy border-navy/10",
};

function getJournalColor(journal: string): string {
    for (const [key, value] of Object.entries(JOURNAL_COLORS)) {
        if (key === "DEFAULT") continue;
        if (journal.toLowerCase().includes(key.toLowerCase())) return value;
    }
    return JOURNAL_COLORS.DEFAULT;
}

interface SourceCardProps {
    source: RetrievedSource;
    index: number;
}

export function SourceCard({ source, index }: SourceCardProps) {
    const [copied, setCopied] = useState(false);

    const handleCopyCitation = () => {
        const citation = `${source.authors}. ${source.title}. ${source.journal}. ${source.year}. DOI: ${source.doi}`;
        navigator.clipboard.writeText(citation);
        setCopied(true);
        setTimeout(() => setCopied(false), 2000);
    };

    const journalColorClass = getJournalColor(source.journal);

    return (
        <Card className="border border-border/50 bg-white shadow-sm transition-shadow hover:shadow-md">
            <CardContent className="p-4">
                {/* Header: index + journal badge + score */}
                <div className="mb-2 flex items-start justify-between gap-2">
                    <div className="flex items-center gap-2">
                        <span className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full bg-teal/10 font-mono text-xs font-bold text-teal">
                            {index}
                        </span>
                        <Badge
                            variant="outline"
                            className={`text-xs font-normal ${journalColorClass}`}
                        >
                            <BookOpen className="mr-1 h-3 w-3" />
                            {source.journal}
                        </Badge>
                    </div>
                    {source.relevanceScore !== undefined && (
                        <Badge
                            variant="outline"
                            className="border-teal/20 bg-teal/5 text-xs font-mono text-teal"
                        >
                            {Math.round(source.relevanceScore * 100)}%
                        </Badge>
                    )}
                </div>

                {/* Title */}
                <h4 className="mb-1 text-sm font-semibold leading-snug text-foreground">
                    {source.title}
                </h4>

                {/* Authors + Year */}
                <p className="mb-2 text-xs text-muted-foreground">
                    {source.authors} · {source.year}
                </p>

                {/* DOI */}
                {source.doi && (
                    <p className="mb-3 font-mono text-xs text-muted-foreground">
                        DOI:{" "}
                        <a
                            href={source.url}
                            target="_blank"
                            rel="noopener noreferrer"
                            className="text-teal hover:underline"
                        >
                            {source.doi}
                        </a>
                    </p>
                )}

                {/* Actions */}
                <div className="flex items-center gap-2">
                    <Tooltip>
                        <TooltipTrigger asChild>
                            <Button
                                variant="outline"
                                size="sm"
                                onClick={handleCopyCitation}
                                className="h-7 gap-1.5 text-xs"
                            >
                                {copied ? (
                                    <>
                                        <Check className="h-3 w-3 text-teal" />
                                        Copied
                                    </>
                                ) : (
                                    <>
                                        <Copy className="h-3 w-3" />
                                        Copy Citation
                                    </>
                                )}
                            </Button>
                        </TooltipTrigger>
                        <TooltipContent>Copy formatted citation</TooltipContent>
                    </Tooltip>

                    <Button
                        variant="outline"
                        size="sm"
                        asChild
                        className="h-7 gap-1.5 text-xs"
                    >
                        <a
                            href={source.url}
                            target="_blank"
                            rel="noopener noreferrer"
                        >
                            <ExternalLink className="h-3 w-3" />
                            View Article
                        </a>
                    </Button>
                </div>
            </CardContent>
        </Card>
    );
}
