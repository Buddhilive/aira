"use client";

import { useState, useEffect } from "react";
import {
    Plus,
    MessageSquare,
    Clock,
    BookMarked,
    Info,
    AlertTriangle,
    FileText,
    Trash2,
    Activity,
} from "lucide-react";

import { Button } from "@/components/ui/button";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Separator } from "@/components/ui/separator";
import {
    Tooltip,
    TooltipContent,
    TooltipTrigger,
} from "@/components/ui/tooltip";
import type { ChatSession, JournalStatus } from "@/lib/types";

/** Default journal status data (placeholder until backend API) */
const DEFAULT_JOURNALS: JournalStatus[] = [
    {
        name: "NEJM",
        articlesIndexed: 1247,
        lastCrawledAt: "2026-02-20",
        color: "bg-blue-500",
    },
    {
        name: "The Lancet",
        articlesIndexed: 983,
        lastCrawledAt: "2026-02-19",
        color: "bg-red-500",
    },
    {
        name: "JAMA",
        articlesIndexed: 856,
        lastCrawledAt: "2026-02-20",
        color: "bg-purple-500",
    },
    {
        name: "BMJ",
        articlesIndexed: 721,
        lastCrawledAt: "2026-02-18",
        color: "bg-green-500",
    },
    {
        name: "Annals of Internal Medicine",
        articlesIndexed: 412,
        lastCrawledAt: "2026-02-17",
        color: "bg-teal",
    },
];

interface ChatSidebarProps {
    activeChatId?: string;
    onNewChat: () => void;
    onSelectChat: (id: string) => void;
}

export function ChatSidebar({
    activeChatId,
    onNewChat,
    onSelectChat,
}: ChatSidebarProps) {
    const [chatHistory, setChatHistory] = useState<ChatSession[]>([]);

    // Load chat history from localStorage
    useEffect(() => {
        try {
            const stored = localStorage.getItem("aira-chat-history");
            if (stored) {
                setChatHistory(JSON.parse(stored));
            }
        } catch {
            // Ignore parsing errors
        }
    }, []);

    const handleDeleteChat = (id: string, e: React.MouseEvent) => {
        e.stopPropagation();
        const updated = chatHistory.filter((c) => c.id !== id);
        setChatHistory(updated);
        localStorage.setItem("aira-chat-history", JSON.stringify(updated));
    };

    return (
        <div className="flex h-full flex-col bg-navy text-white">
            {/* Logo & Branding */}
            <div className="p-5">
                <div className="flex items-center gap-2.5">
                    <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-teal/20">
                        <Activity className="h-5 w-5 text-teal" />
                    </div>
                    <div>
                        <h1 className="text-lg font-bold tracking-tight">AIRA</h1>
                        <p className="text-[10px] uppercase tracking-widest text-white/50">
                            Evidence-Based Clinical Answers
                        </p>
                    </div>
                </div>
            </div>

            {/* New Chat Button */}
            <div className="px-4 pb-3">
                <Button
                    onClick={onNewChat}
                    className="w-full gap-2 bg-teal text-white hover:bg-teal-light"
                >
                    <Plus className="h-4 w-4" />
                    New Chat
                </Button>
            </div>

            <Separator className="bg-white/10" />

            {/* Chat History */}
            <div className="flex-1 overflow-hidden">
                <div className="px-4 py-3">
                    <p className="flex items-center gap-1.5 text-[11px] font-medium uppercase tracking-wider text-white/40">
                        <Clock className="h-3 w-3" />
                        Recent Chats
                    </p>
                </div>
                <ScrollArea className="h-[calc(100%-40px)] px-2">
                    {chatHistory.length === 0 ? (
                        <p className="px-4 py-6 text-center text-xs text-white/30">
                            No chat history yet.
                            <br />
                            Start a new conversation!
                        </p>
                    ) : (
                        <div className="space-y-0.5">
                            {chatHistory.map((chat) => (
                                <button
                                    key={chat.id}
                                    onClick={() => onSelectChat(chat.id)}
                                    className={`group flex w-full items-center gap-2 rounded-lg px-3 py-2.5 text-left text-sm transition-colors ${activeChatId === chat.id
                                            ? "bg-white/15 text-white"
                                            : "text-white/70 hover:bg-white/8 hover:text-white"
                                        }`}
                                >
                                    <MessageSquare className="h-4 w-4 shrink-0 opacity-50" />
                                    <span className="flex-1 truncate">{chat.title}</span>
                                    <Tooltip>
                                        <TooltipTrigger asChild>
                                            <span
                                                onClick={(e) => handleDeleteChat(chat.id, e)}
                                                className="opacity-0 transition-opacity group-hover:opacity-100"
                                            >
                                                <Trash2 className="h-3.5 w-3.5 text-white/40 hover:text-red-400" />
                                            </span>
                                        </TooltipTrigger>
                                        <TooltipContent side="right">Delete chat</TooltipContent>
                                    </Tooltip>
                                </button>
                            ))}
                        </div>
                    )}
                </ScrollArea>
            </div>

            <Separator className="bg-white/10" />

            {/* Journal Index Status */}
            <div className="px-4 py-3">
                <p className="mb-2.5 flex items-center gap-1.5 text-[11px] font-medium uppercase tracking-wider text-white/40">
                    <BookMarked className="h-3 w-3" />
                    Indexed Journals
                </p>
                <div className="space-y-1.5">
                    {DEFAULT_JOURNALS.map((journal) => (
                        <div key={journal.name} className="flex items-center gap-2 text-xs">
                            <span
                                className={`h-2 w-2 shrink-0 rounded-full ${journal.color}`}
                            />
                            <span className="flex-1 truncate text-white/60">
                                {journal.name}
                            </span>
                            <span className="font-mono text-white/30">
                                {journal.articlesIndexed.toLocaleString()}
                            </span>
                        </div>
                    ))}
                </div>
            </div>

            <Separator className="bg-white/10" />

            {/* Footer Links */}
            <div className="space-y-0.5 p-3">
                {[
                    { icon: Info, label: "About", href: "#" },
                    { icon: AlertTriangle, label: "Disclaimer", href: "#" },
                    { icon: FileText, label: "API Docs", href: "#" },
                ].map((link) => (
                    <a
                        key={link.label}
                        href={link.href}
                        className="flex items-center gap-2 rounded-md px-2 py-1.5 text-xs text-white/40 transition-colors hover:bg-white/5 hover:text-white/70"
                    >
                        <link.icon className="h-3.5 w-3.5" />
                        {link.label}
                    </a>
                ))}
            </div>
        </div>
    );
}
