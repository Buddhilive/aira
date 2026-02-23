"use client";

import { useRef, useCallback, useEffect, type KeyboardEvent } from "react";
import { Send, AlertTriangle, Loader2 } from "lucide-react";

import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import {
    Tooltip,
    TooltipContent,
    TooltipTrigger,
} from "@/components/ui/tooltip";

const EXAMPLE_QUERIES = [
    "What is first-line treatment for Type 2 DM?",
    "Evidence for statins in primary prevention?",
    "Antibiotic choice for community-acquired pneumonia?",
];

const MAX_CHARS = 2000;

interface ChatInputProps {
    onSend: (text: string) => void;
    isStreaming: boolean;
    onStop?: () => void;
}

export function ChatInput({ onSend, isStreaming, onStop }: ChatInputProps) {
    const textareaRef = useRef<HTMLTextAreaElement>(null);

    // Auto-resize textarea
    const adjustHeight = useCallback(() => {
        const textarea = textareaRef.current;
        if (textarea) {
            textarea.style.height = "auto";
            textarea.style.height = `${Math.min(textarea.scrollHeight, 200)}px`;
        }
    }, []);

    // Focus on mount
    useEffect(() => {
        textareaRef.current?.focus();
    }, []);

    const handleSubmit = useCallback(() => {
        const textarea = textareaRef.current;
        if (!textarea) return;
        const text = textarea.value.trim();
        if (!text || isStreaming) return;

        onSend(text);
        textarea.value = "";
        textarea.style.height = "auto";
    }, [onSend, isStreaming]);

    const handleKeyDown = (e: KeyboardEvent<HTMLTextAreaElement>) => {
        if (e.key === "Enter" && !e.shiftKey) {
            e.preventDefault();
            handleSubmit();
        }
    };

    const handleExampleClick = (query: string) => {
        if (textareaRef.current) {
            textareaRef.current.value = query;
            adjustHeight();
            textareaRef.current.focus();
        }
    };

    const charCount = textareaRef.current?.value?.length ?? 0;

    return (
        <div className="border-t border-border/50 bg-white">
            {/* Example query chips */}
            <div className="flex gap-2 overflow-x-auto px-4 pt-3 pb-1 custom-scrollbar">
                {EXAMPLE_QUERIES.map((query) => (
                    <button
                        key={query}
                        onClick={() => handleExampleClick(query)}
                        disabled={isStreaming}
                        className="shrink-0 rounded-full border border-teal/20 bg-teal/5 px-3 py-1.5 text-xs text-teal transition-all hover:border-teal/40 hover:bg-teal/10 disabled:opacity-50"
                    >
                        {query}
                    </button>
                ))}
            </div>

            {/* Input area */}
            <div className="flex items-end gap-2 px-4 py-3">
                <div className="relative flex-1">
                    <textarea
                        ref={textareaRef}
                        placeholder="Ask a clinical question..."
                        rows={1}
                        maxLength={MAX_CHARS}
                        disabled={isStreaming}
                        onChange={adjustHeight}
                        onKeyDown={handleKeyDown}
                        className="w-full resize-none rounded-xl border border-border/60 bg-chat-bg px-4 py-3 pr-16 text-sm text-foreground placeholder:text-muted-foreground/60 focus:border-teal/40 focus:outline-none focus:ring-2 focus:ring-teal/20 disabled:opacity-60"
                    />
                    {/* Character count */}
                    <span
                        className={`absolute bottom-2.5 right-3 font-mono text-[10px] ${charCount > MAX_CHARS * 0.9
                                ? "text-amber-warn"
                                : "text-muted-foreground/40"
                            }`}
                    >
                        {charCount}/{MAX_CHARS}
                    </span>
                </div>

                {/* Send / Stop button */}
                {isStreaming ? (
                    <Button
                        onClick={onStop}
                        variant="outline"
                        size="icon"
                        className="h-11 w-11 shrink-0 rounded-xl border-red-200 text-red-500 hover:bg-red-50"
                    >
                        <Loader2 className="h-4 w-4 animate-spin" />
                    </Button>
                ) : (
                    <Tooltip>
                        <TooltipTrigger asChild>
                            <Button
                                onClick={handleSubmit}
                                size="icon"
                                className="h-11 w-11 shrink-0 rounded-xl bg-teal text-white hover:bg-teal-light"
                            >
                                <Send className="h-4 w-4" />
                            </Button>
                        </TooltipTrigger>
                        <TooltipContent side="top" className="max-w-[260px]">
                            <div className="flex items-start gap-2">
                                <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0 text-amber-warn" />
                                <p className="text-xs">
                                    AIRA provides AI-generated answers. Always verify with
                                    clinical guidelines and professional judgement.
                                </p>
                            </div>
                        </TooltipContent>
                    </Tooltip>
                )}
            </div>
        </div>
    );
}
