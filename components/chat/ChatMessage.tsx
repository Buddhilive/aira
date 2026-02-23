"use client";

import { useState } from "react";
import ReactMarkdown from "react-markdown";
import remarkGfm from "remark-gfm";
import {
    AlertTriangle,
    ChevronDown,
    ChevronUp,
    BookOpen,
    ExternalLink,
} from "lucide-react";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import type { UIMessage } from "ai";
import type { RetrievedSource } from "@/lib/types";

interface ChatMessageProps {
    message: UIMessage;
    sources?: RetrievedSource[];
    isStreaming?: boolean;
}

/** Replace inline citation patterns with superscript numbered references */
function replaceCitations(text: string): string {
    let index = 1;
    return text.replace(
        /\[([^\]]*?et\s+al\.?),\s*([^,\]]+),\s*(\d{4}),\s*(?:DOI:\s*)?(\S+?)\]/gi,
        () => {
            const sup = `<sup class="citation-ref">[${index}]</sup>`;
            index++;
            return sup;
        }
    );
}

function TypingIndicator() {
    return (
        <div className="flex items-center gap-1.5 px-4 py-3">
            <div className="typing-dot h-2 w-2 rounded-full bg-teal" />
            <div className="typing-dot h-2 w-2 rounded-full bg-teal" />
            <div className="typing-dot h-2 w-2 rounded-full bg-teal" />
        </div>
    );
}

function DisclaimerBadge() {
    return (
        <Badge
            variant="outline"
            className="mt-2 gap-1 border-amber-warn/30 bg-amber-warn/5 text-amber-warn text-xs font-normal"
        >
            <AlertTriangle className="h-3 w-3" />
            AI-generated — verify with clinical guidelines
        </Badge>
    );
}

export function ChatMessage({
    message,
    sources = [],
    isStreaming = false,
}: ChatMessageProps) {
    const [sourcesExpanded, setSourcesExpanded] = useState(false);
    const isUser = message.role === "user";

    // Extract text content from message parts
    const textContent = message.parts
        ?.filter((p) => p.type === "text")
        .map((p) => p.text)
        .join("\n\n");

    // Show typing indicator for assistant messages that are still empty while streaming
    if (!isUser && isStreaming && !textContent) {
        return (
            <div className="animate-message-in flex justify-start">
                <Card className="max-w-[85%] border border-border/50 bg-white shadow-sm">
                    <TypingIndicator />
                </Card>
            </div>
        );
    }

    if (!textContent) return null;

    // Process citations for display
    const processedText = isUser ? textContent : replaceCitations(textContent);

    return (
        <div
            className={`animate-message-in flex ${isUser ? "justify-end" : "justify-start"
                }`}
        >
            <div className={`max-w-[85%] ${isUser ? "" : "space-y-2"}`}>
                {/* Message bubble */}
                <Card
                    className={`px-4 py-3 shadow-sm ${isUser
                            ? "border-0 bg-navy text-white"
                            : "border border-border/50 bg-white"
                        }`}
                >
                    {isUser ? (
                        <p className="text-sm leading-relaxed whitespace-pre-wrap">
                            {textContent}
                        </p>
                    ) : (
                        <div
                            className={`prose-medical ${isStreaming ? "animate-stream-text" : ""}`}
                        >
                            <ReactMarkdown
                                remarkPlugins={[remarkGfm]}
                                components={{
                                    // Render citation superscripts as HTML
                                    p: ({ children, ...props }) => {
                                        if (typeof children === "string" && children.includes("<sup")) {
                                            return (
                                                <p
                                                    {...props}
                                                    dangerouslySetInnerHTML={{ __html: replaceCitations(children) }}
                                                />
                                            );
                                        }
                                        return <p {...props}>{children}</p>;
                                    },
                                    // Style code blocks with JetBrains Mono
                                    code: ({ children, className, ...props }) => {
                                        const isInline = !className;
                                        return isInline ? (
                                            <code
                                                className="rounded bg-muted px-1.5 py-0.5 font-mono text-xs text-navy"
                                                {...props}
                                            >
                                                {children}
                                            </code>
                                        ) : (
                                            <code className={`font-mono ${className}`} {...props}>
                                                {children}
                                            </code>
                                        );
                                    },
                                    // External links open in new tab
                                    a: ({ children, href, ...props }) => (
                                        <a
                                            href={href}
                                            target="_blank"
                                            rel="noopener noreferrer"
                                            className="inline-flex items-center gap-0.5 text-teal underline decoration-teal/30 hover:decoration-teal"
                                            {...props}
                                        >
                                            {children}
                                            <ExternalLink className="h-3 w-3" />
                                        </a>
                                    ),
                                }}
                            >
                                {processedText}
                            </ReactMarkdown>
                        </div>
                    )}
                </Card>

                {/* Disclaimer + Sources for assistant messages */}
                {!isUser && (
                    <>
                        <DisclaimerBadge />

                        {sources.length > 0 && (
                            <div className="mt-1">
                                <Button
                                    variant="ghost"
                                    size="sm"
                                    onClick={() => setSourcesExpanded(!sourcesExpanded)}
                                    className="h-7 gap-1.5 px-2 text-xs text-muted-foreground hover:text-teal"
                                >
                                    <BookOpen className="h-3.5 w-3.5" />
                                    {sources.length} Source{sources.length !== 1 ? "s" : ""}
                                    {sourcesExpanded ? (
                                        <ChevronUp className="h-3 w-3" />
                                    ) : (
                                        <ChevronDown className="h-3 w-3" />
                                    )}
                                </Button>

                                {sourcesExpanded && (
                                    <div className="animate-message-in mt-2 space-y-1.5 pl-2">
                                        {sources.map((source, i) => (
                                            <div
                                                key={source.id}
                                                className="flex items-start gap-2 rounded-md border border-border/40 bg-muted/30 px-3 py-2 text-xs"
                                            >
                                                <span className="mt-0.5 font-mono text-teal font-semibold">
                                                    [{i + 1}]
                                                </span>
                                                <div className="min-w-0 flex-1">
                                                    <p className="font-medium text-foreground truncate">
                                                        {source.title}
                                                    </p>
                                                    <p className="text-muted-foreground">
                                                        {source.journal} · {source.year}
                                                    </p>
                                                    {source.doi && (
                                                        <a
                                                            href={source.url}
                                                            target="_blank"
                                                            rel="noopener noreferrer"
                                                            className="mt-0.5 inline-flex items-center gap-1 font-mono text-teal hover:underline"
                                                        >
                                                            DOI: {source.doi}
                                                            <ExternalLink className="h-2.5 w-2.5" />
                                                        </a>
                                                    )}
                                                </div>
                                            </div>
                                        ))}
                                    </div>
                                )}
                            </div>
                        )}
                    </>
                )}
            </div>
        </div>
    );
}
