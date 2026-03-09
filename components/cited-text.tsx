"use client";

import { useMemo } from "react";
import {
    InlineCitation,
    InlineCitationCard,
    InlineCitationCardTrigger,
    InlineCitationCardBody,
    InlineCitationCarousel,
    InlineCitationCarouselContent,
    InlineCitationCarouselItem,
    InlineCitationCarouselHeader,
    InlineCitationCarouselIndex,
    InlineCitationCarouselPrev,
    InlineCitationCarouselNext,
    InlineCitationSource,
} from "@/components/ai-elements/inline-citation";

export interface SourceInfo {
    url: string;
    title: string;
    sourceId: string;
}

interface CitedReferencesProps {
    text: string;
    sources: SourceInfo[];
}

/**
 * Extracts [Source N] references from text and renders them as inline citation
 * badges. Each badge shows a hoverable card with the PubMed source title and URL.
 * Only renders the referenced sources, not all available sources.
 */
export function CitedReferences({ text, sources }: CitedReferencesProps) {
    const referencedSources = useMemo(() => {
        const regex = /\[Source\s+(\d+)\]/g;
        const seen = new Set<number>();
        let match: RegExpExecArray | null;

        while ((match = regex.exec(text)) !== null) {
            seen.add(parseInt(match[1], 10));
        }

        return Array.from(seen)
            .sort((a, b) => a - b)
            .map(num => ({ num, source: sources[num - 1] }))
            .filter(({ source }) => source !== undefined);
    }, [text, sources]);

    if (referencedSources.length === 0) return null;

    return (
        <div className="mt-3 flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
            <span className="font-medium">References:</span>
            {referencedSources.map(({ num, source }) => (
                <InlineCitation key={`ref-${num}`}>
                    <InlineCitationCard>
                        <InlineCitationCardTrigger sources={[source.url]} />
                        <InlineCitationCardBody>
                            <InlineCitationCarousel>
                                <InlineCitationCarouselHeader>
                                    <InlineCitationCarouselPrev />
                                    <InlineCitationCarouselNext />
                                    <InlineCitationCarouselIndex />
                                </InlineCitationCarouselHeader>
                                <InlineCitationCarouselContent>
                                    <InlineCitationCarouselItem>
                                        <InlineCitationSource
                                            title={source.title}
                                            url={source.url}
                                            description={`Source ${num} — Click the URL to view the full article on PubMed.`}
                                        />
                                    </InlineCitationCarouselItem>
                                </InlineCitationCarouselContent>
                            </InlineCitationCarousel>
                        </InlineCitationCardBody>
                    </InlineCitationCard>
                </InlineCitation>
            ))}
        </div>
    );
}
