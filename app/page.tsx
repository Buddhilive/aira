"use client";

import { useState, useRef, useEffect, useCallback } from "react";
import { Menu, X } from "lucide-react";

import { useMedicalChat } from "@/lib/use-medical-chat";
import { ChatMessage } from "@/components/chat/ChatMessage";
import { ChatInput } from "@/components/chat/ChatInput";
import { ChatSidebar } from "@/components/chat/ChatSidebar";
import { EvidencePanel } from "@/components/chat/EvidencePanel";
import { Button } from "@/components/ui/button";
import { ScrollArea } from "@/components/ui/scroll-area";

export default function ChatPage() {
  const { messages, sendMessage, status, sources, clearSources, stop, error } =
    useMedicalChat();

  const [evidenceOpen, setEvidenceOpen] = useState(true);
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [chatId, setChatId] = useState<string>(() =>
    crypto.randomUUID()
  );
  const messagesEndRef = useRef<HTMLDivElement>(null);

  const isStreaming = status === "streaming" || status === "submitted";

  // Auto-scroll to bottom on new messages
  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages]);

  // Handle sending a message
  const handleSend = useCallback(
    (text: string) => {
      sendMessage({ text });
    },
    [sendMessage]
  );

  // Handle new chat
  const handleNewChat = useCallback(() => {
    window.location.reload();
  }, []);

  // Handle selecting a chat (placeholder)
  const handleSelectChat = useCallback((id: string) => {
    setChatId(id);
  }, []);

  return (
    <div className="grid h-screen grid-cols-1 lg:grid-cols-[260px_1fr] xl:grid-cols-[260px_1fr_320px]">
      {/* Mobile sidebar toggle */}
      <Button
        variant="ghost"
        size="icon"
        onClick={() => setSidebarOpen(!sidebarOpen)}
        className="fixed left-3 top-3 z-50 h-9 w-9 rounded-lg border border-border/50 bg-white shadow-sm lg:hidden"
      >
        {sidebarOpen ? (
          <X className="h-4 w-4" />
        ) : (
          <Menu className="h-4 w-4" />
        )}
      </Button>

      {/* Left Sidebar */}
      <aside
        className={`fixed inset-y-0 left-0 z-40 w-[280px] transform transition-transform duration-300 lg:relative lg:z-auto lg:w-auto lg:translate-x-0 ${sidebarOpen ? "translate-x-0" : "-translate-x-full"
          }`}
      >
        <ChatSidebar
          activeChatId={chatId}
          onNewChat={handleNewChat}
          onSelectChat={handleSelectChat}
        />
      </aside>

      {/* Mobile sidebar overlay */}
      {sidebarOpen && (
        <div
          className="fixed inset-0 z-30 bg-black/40 lg:hidden"
          onClick={() => setSidebarOpen(false)}
        />
      )}

      {/* Center: Chat Area */}
      <main className="relative flex h-screen flex-col overflow-hidden bg-chat-bg">
        {/* Header */}
        <header className="flex items-center justify-between border-b border-border/50 bg-white/80 px-4 py-3 backdrop-blur-sm lg:px-6">
          <div className="flex items-center gap-3 pl-10 lg:pl-0">
            <h2 className="text-sm font-semibold text-foreground">
              Clinical Assistant
            </h2>
            {isStreaming && (
              <span className="flex items-center gap-1.5 text-xs text-teal">
                <span className="h-1.5 w-1.5 animate-pulse rounded-full bg-teal" />
                Analyzing evidence...
              </span>
            )}
          </div>
          {error && (
            <span className="text-xs text-red-500">
              Connection error — please retry
            </span>
          )}
        </header>

        {/* Messages */}
        <ScrollArea className="flex-1 px-4 py-6 lg:px-8 custom-scrollbar">
          {messages.length === 0 ? (
            <div className="flex h-full flex-col items-center justify-center text-center">
              <div className="mb-6 flex h-16 w-16 items-center justify-center rounded-2xl bg-teal/10">
                <svg
                  viewBox="0 0 24 24"
                  className="h-8 w-8 text-teal"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth={1.5}
                >
                  <path d="M12 6v6l4 2" strokeLinecap="round" />
                  <circle cx="12" cy="12" r="10" />
                </svg>
              </div>
              <h3 className="mb-2 text-lg font-semibold text-foreground">
                Welcome to AIRA
              </h3>
              <p className="max-w-md text-sm text-muted-foreground">
                Ask any clinical question and receive evidence-based answers
                backed by peer-reviewed medical literature. Citations are
                automatically linked to source articles.
              </p>
            </div>
          ) : (
            <div className="mx-auto max-w-3xl space-y-6">
              {messages.map((message, i) => (
                <ChatMessage
                  key={message.id}
                  message={message}
                  sources={
                    message.role === "assistant" &&
                      i === messages.length - 1
                      ? sources
                      : []
                  }
                  isStreaming={
                    isStreaming && i === messages.length - 1
                  }
                />
              ))}
              <div ref={messagesEndRef} />
            </div>
          )}
        </ScrollArea>

        {/* Input */}
        <ChatInput
          onSend={handleSend}
          isStreaming={isStreaming}
          onStop={stop}
        />
      </main>

      {/* Right: Evidence Panel (xl+ only, collapsible) */}
      <aside className="hidden xl:block">
        <EvidencePanel
          sources={sources}
          isOpen={evidenceOpen}
          onToggle={() => setEvidenceOpen(!evidenceOpen)}
        />
      </aside>
    </div>
  );
}
