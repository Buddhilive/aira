"use client";

import { useState, useMemo } from "react";
import {
    PanelRightClose,
    PanelRightOpen,
    Filter,
    Download,
    Check,
    FileText,
} from "lucide-react";

import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Separator } from "@/components/ui/separator";
import { SourceCard } from "@/components/chat/SourceCard";
import type { RetrievedSource } from "@/lib/types";

interface EvidencePanelProps {
    sources: RetrievedSource[];
    isOpen: boolean;
    onToggle: () => void;
}

export function EvidencePanel({
    sources,
    isOpen,
    onToggle,
}: EvidencePanelProps) {
    const [filterJournal, setFilterJournal] = useState<string | null>(null);
    const [exportCopied, setExportCopied] = useState(false);

    // Get unique journals for filter
    const journals = useMemo(() => {
        const unique = new Set(sources.map((s) => s.journal));
        return Array.from(unique).sort();
    }, [sources]);

    // Filtered sources
    const filteredSources = useMemo(() => {
        if (!filterJournal) return sources;
        return sources.filter((s) => s.journal === filterJournal);
    }, [sources, filterJournal]);

    // Export formatted bibliography
    const handleExport = () => {
        const bibliography = sources
            .map(
                (s, i) =>
                    `[${i + 1}] ${s.authors}. ${s.title}. ${s.journal}. ${s.year}. DOI: ${s.doi}`
            )
            .join("\n\n");

        navigator.clipboard.writeText(bibliography);
        setExportCopied(true);
        setTimeout(() => setExportCopied(false), 2000);
    };

    // Toggle button (always visible)
    const toggleButton = (
        <Button
            variant="ghost"
            size="icon"
            onClick={onToggle}
            className="fixed right-3 top-3 z-40 h-9 w-9 rounded-lg border border-border/50 bg-white shadow-sm hover:bg-muted lg:static lg:border-0 lg:bg-transparent lg:shadow-none"
        >
            {isOpen ? (
                <PanelRightClose className="h-4 w-4" />
            ) : (
                <PanelRightOpen className="h-4 w-4" />
            )}
        </Button>
    );

    if (!isOpen) {
        return (
            <div className="hidden items-start pt-3 lg:flex">
                {toggleButton}
            </div>
        );
    }

    return (
        <div className="flex h-full flex-col border-l border-border/50 bg-white">
            {/* Header */}
            <div className="flex items-center justify-between border-b border-border/50 px-4 py-3">
                <div className="flex items-center gap-2">
                    <FileText className="h-4 w-4 text-teal" />
                    <h2 className="text-sm font-semibold">Evidence Sources</h2>
                    {sources.length > 0 && (
                        <Badge variant="secondary" className="text-xs">
                            {sources.length}
                        </Badge>
                    )}
                </div>
                {toggleButton}
            </div>

            {sources.length === 0 ? (
                <div className="flex flex-1 flex-col items-center justify-center px-6 text-center">
                    <div className="mb-3 flex h-12 w-12 items-center justify-center rounded-full bg-muted">
                        <FileText className="h-6 w-6 text-muted-foreground/50" />
                    </div>
                    <p className="text-sm font-medium text-muted-foreground">
                        No sources yet
                    </p>
                    <p className="mt-1 text-xs text-muted-foreground/60">
                        Ask a clinical question to retrieve evidence from indexed journals.
                    </p>
                </div>
            ) : (
                <>
                    {/* Journal filter */}
                    {journals.length > 1 && (
                        <div className="flex items-center gap-2 overflow-x-auto px-4 py-2.5 border-b border-border/30 custom-scrollbar">
                            <Filter className="h-3.5 w-3.5 shrink-0 text-muted-foreground" />
                            <button
                                onClick={() => setFilterJournal(null)}
                                className={`shrink-0 rounded-full px-2.5 py-1 text-xs transition-colors ${!filterJournal
                                        ? "bg-teal/10 text-teal font-medium"
                                        : "text-muted-foreground hover:bg-muted"
                                    }`}
                            >
                                All
                            </button>
                            {journals.map((j) => (
                                <button
                                    key={j}
                                    onClick={() =>
                                        setFilterJournal(filterJournal === j ? null : j)
                                    }
                                    className={`shrink-0 rounded-full px-2.5 py-1 text-xs transition-colors ${filterJournal === j
                                            ? "bg-teal/10 text-teal font-medium"
                                            : "text-muted-foreground hover:bg-muted"
                                        }`}
                                >
                                    {j}
                                </button>
                            ))}
                        </div>
                    )}

                    {/* Source list */}
                    <ScrollArea className="flex-1 px-3 py-3 custom-scrollbar">
                        <div className="space-y-3">
                            {filteredSources.map((source, i) => (
                                <SourceCard key={source.id} source={source} index={i + 1} />
                            ))}
                        </div>
                    </ScrollArea>

                    {/* Export button */}
                    <Separator />
                    <div className="p-3">
                        <Button
                            onClick={handleExport}
                            variant="outline"
                            size="sm"
                            className="w-full gap-2 text-xs"
                        >
                            {exportCopied ? (
                                <>
                                    <Check className="h-3.5 w-3.5 text-teal" />
                                    Bibliography Copied!
                                </>
                            ) : (
                                <>
                                    <Download className="h-3.5 w-3.5" />
                                    Export Citations
                                </>
                            )}
                        </Button>
                    </div>
                </>
            )}
        </div>
    );
}
