"use client";

import type { PromptInputMessage } from "@/components/ai-elements/prompt-input";

import {
    Attachment,
    AttachmentPreview,
    AttachmentRemove,
    Attachments,
} from "@/components/ai-elements/attachments";
import {
    Conversation,
    ConversationContent,
    ConversationScrollButton,
} from "@/components/ai-elements/conversation";
import {
    Message,
    MessageBranch,
    MessageBranchContent,
    MessageContent,
    MessageResponse,
} from "@/components/ai-elements/message";
import {
    PromptInput,
    PromptInputActionAddAttachments,
    PromptInputActionMenu,
    PromptInputActionMenuContent,
    PromptInputActionMenuTrigger,
    PromptInputBody,
    PromptInputButton,
    PromptInputFooter,
    PromptInputHeader,
    PromptInputSubmit,
    PromptInputTextarea,
    PromptInputTools,
    usePromptInputAttachments,
} from "@/components/ai-elements/prompt-input";
import { SpeechInput } from "@/components/ai-elements/speech-input";
import { Source, Sources, SourcesContent, SourcesTrigger } from "@/components/ai-elements/sources";
import { Reasoning, ReasoningContent, ReasoningTrigger } from "@/components/ai-elements/reasoning";
import { Shimmer } from "@/components/ai-elements/shimmer";
import { CitedReferences, type SourceInfo } from "@/components/cited-text";
import { Suggestion, Suggestions } from "@/components/ai-elements/suggestion";
import {
    Tooltip,
    TooltipContent,
    TooltipTrigger,
} from "@/components/ui/tooltip";

import { DatabaseIcon } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { toast } from "sonner";
import { useChat } from "@ai-sdk/react";

const suggestions = [
    "What are the latest guidelines for hypertension management?",
    "Summarize evidence on statin therapy for primary prevention",
    "What does the evidence say about metformin in type 2 diabetes?",
    "Explain the current treatment approach for community-acquired pneumonia",
    "What are evidence-based interventions for chronic pain management?",
    "Summarize recent meta-analyses on anticoagulation in atrial fibrillation",
];


const AttachmentItem = ({
    attachment,
    onRemove,
}: {
    attachment: any;
    onRemove: (id: string) => void;
}) => {
    const handleRemove = useCallback(() => {
        onRemove(attachment.id);
    }, [onRemove, attachment.id]);

    return (
        <Attachment data={attachment} onRemove={handleRemove}>
            <AttachmentPreview />
            <AttachmentRemove />
        </Attachment>
    );
};

const PromptInputAttachmentsDisplay = () => {
    const attachments = usePromptInputAttachments();

    const handleRemove = useCallback(
        (id: string) => {
            attachments.remove(id);
        },
        [attachments]
    );

    if (attachments.files.length === 0) {
        return null;
    }

    return (
        <Attachments variant="inline">
            {attachments.files.map((attachment) => (
                <AttachmentItem
                    attachment={attachment}
                    key={attachment.id}
                    onRemove={handleRemove}
                />
            ))}
        </Attachments>
    );
};

const SuggestionItem = ({
    suggestion,
    onClick,
}: {
    suggestion: string;
    onClick: (suggestion: string) => void;
}) => {
    const handleClick = useCallback(() => {
        onClick(suggestion);
    }, [onClick, suggestion]);

    return <Suggestion onClick={handleClick} suggestion={suggestion} />;
};

export default function ChatPage() {
    const [useKnowledgeBase, setUseKnowledgeBase] = useState<boolean>(false);
    const [knowledgeBaseAvailable, setKnowledgeBaseAvailable] = useState<boolean>(false);
    const [knowledgeBaseLoading, setKnowledgeBaseLoading] = useState<boolean>(true);
    const [inputValue, setInputValue] = useState<string>("");

    // Check if ChromaDB has data on mount and periodically
    useEffect(() => {
        const checkKnowledgeBase = async () => {
            try {
                const res = await fetch("/api/chroma/stats");
                if (res.ok) {
                    const stats = await res.json();
                    setKnowledgeBaseAvailable(stats.has_data === true);
                } else {
                    setKnowledgeBaseAvailable(false);
                }
            } catch {
                setKnowledgeBaseAvailable(false);
            } finally {
                setKnowledgeBaseLoading(false);
            }
        };

        checkKnowledgeBase();
        // Re-check every 30 seconds in case data is imported
        const interval = setInterval(checkKnowledgeBase, 30000);
        return () => clearInterval(interval);
    }, []);

    // If knowledge base becomes unavailable, disable the toggle
    useEffect(() => {
        if (!knowledgeBaseAvailable && useKnowledgeBase) {
            setUseKnowledgeBase(false);
        }
    }, [knowledgeBaseAvailable, useKnowledgeBase]);

    // Using useChat from @ai-sdk/react with new API
    const { messages, status, sendMessage } = useChat({
        // transport defaults to /api/chat endpoint
    });

    const handleCustomSubmit = useCallback(
        (message: PromptInputMessage) => {
            const hasText = Boolean(message.text);
            const hasAttachments = Boolean(message.files?.length);

            if (!(hasText || hasAttachments)) {
                return;
            }

            if (message.files?.length) {
                toast.success("Files attached", {
                    description: `${message.files.length} file(s) attached to message`,
                });
            }

            sendMessage(
                {
                    text: message.text || "Sent with attachments",
                    files: message.files,
                },
                {
                    body: { useKnowledgeBase }
                }
            );
            setInputValue("");
        },
        [sendMessage, useKnowledgeBase]
    );

    const handleSuggestionClick = useCallback(
        (suggestion: string) => {
            sendMessage({ text: suggestion }, { body: { useKnowledgeBase } });
        },
        [sendMessage, useKnowledgeBase]
    );

    const handleTranscriptionChange = useCallback((transcript: string) => {
        setInputValue(inputValue ? `${inputValue} ${transcript}` : transcript);
    }, [inputValue]);

    const handleTextChange = useCallback(
        (event: React.ChangeEvent<HTMLTextAreaElement>) => {
            setInputValue(event.target.value);
        },
        []
    );

    const toggleKnowledgeBase = useCallback(() => {
        if (!knowledgeBaseAvailable) {
            toast.error("Knowledge Base Unavailable", {
                description: "No data found in the knowledge base. Import PubMed data from the Evidence page first.",
            });
            return;
        }
        setUseKnowledgeBase((prev) => !prev);
    }, [knowledgeBaseAvailable]);

    const isStreaming = status === 'streaming' || status === 'submitted';
    const isSubmitDisabled = isStreaming || !inputValue.trim();

    const knowledgeBaseTooltip = knowledgeBaseLoading
        ? "Checking knowledge base..."
        : knowledgeBaseAvailable
            ? useKnowledgeBase
                ? "Knowledge Base active — answers will use PubMed evidence"
                : "Enable Knowledge Base for evidence-based answers"
            : "No data in knowledge base. Import data from the Evidence page.";

    return (
        <div className="flex h-[calc(100vh-80px)] flex-col divide-y overflow-hidden">
            <Conversation>
                <ConversationContent>
                    {messages.map((message, messageIndex) => {
                        // Collect source-url parts for this assistant message
                        const sourceParts = message.role === "assistant"
                            ? message.parts.filter((part: any) => part.type === 'source-url')
                            : [];
                        // Deduplicate sources by URL
                        const uniqueSources = sourceParts.filter(
                            (part: any, index: number, self: any[]) =>
                                self.findIndex((p: any) => p.url === part.url) === index
                        );
                        // Consolidate reasoning parts
                        const reasoningParts = message.role === "assistant"
                            ? message.parts.filter((part: any) => part.type === 'reasoning')
                            : [];
                        const reasoningText = reasoningParts.map((part: any) => part.text).join("\n\n");
                        const hasReasoning = reasoningParts.length > 0;
                        const isLastMessage = messageIndex === messages.length - 1;
                        const lastPart = message.parts.at(-1) as any;
                        const isReasoningStreaming = isLastMessage && isStreaming && lastPart?.type === 'reasoning';

                        return (
                            <MessageBranch defaultBranch={0} key={message.id}>
                                <MessageBranchContent>
                                    <Message
                                        from={message.role === "user" ? "user" : "assistant"}
                                        key={message.id}
                                    >
                                        <div>
                                            {uniqueSources.length > 0 && (
                                                <Sources>
                                                    <SourcesTrigger count={uniqueSources.length} />
                                                    <SourcesContent>
                                                        {uniqueSources.map((part: any, i: number) => (
                                                            <Source
                                                                key={`${message.id}-source-${i}`}
                                                                href={part.url}
                                                                title={part.title || part.url}
                                                            />
                                                        ))}
                                                    </SourcesContent>
                                                </Sources>
                                            )}
                                            {hasReasoning && (
                                                <Reasoning className="w-full" isStreaming={isReasoningStreaming}>
                                                    <ReasoningTrigger />
                                                    <ReasoningContent>{reasoningText}</ReasoningContent>
                                                </Reasoning>
                                            )}
                                            <MessageContent>
                                                {message.parts.map((part: any, index: number) => {
                                                    if (part.type === 'text') {
                                                        return <MessageResponse key={index}>{part.text}</MessageResponse>;
                                                    }
                                                    return null;
                                                })}
                                            </MessageContent>
                                            {uniqueSources.length > 0 && (() => {
                                                const sourceInfos: SourceInfo[] = uniqueSources.map((s: any) => ({
                                                    url: s.url,
                                                    title: s.title || s.url,
                                                    sourceId: s.sourceId || '',
                                                }));
                                                const fullText = message.parts
                                                    .filter((p: any) => p.type === 'text')
                                                    .map((p: any) => p.text)
                                                    .join('');
                                                return <CitedReferences text={fullText} sources={sourceInfos} />;
                                            })()}
                                        </div>
                                    </Message>
                                </MessageBranchContent>
                            </MessageBranch>
                        );
                    })}
                    {status === 'submitted' && (
                        <Message from="assistant">
                            <MessageContent>
                                <Shimmer className="text-sm" duration={1.5}>Thinking...</Shimmer>
                            </MessageContent>
                        </Message>
                    )}
                </ConversationContent>
                <ConversationScrollButton />
            </Conversation>
            <div className="grid shrink-0 gap-4 pt-4">
                <Suggestions className="px-4">
                    {suggestions.map((suggestion) => (
                        <SuggestionItem
                            key={suggestion}
                            onClick={handleSuggestionClick}
                            suggestion={suggestion}
                        />
                    ))}
                </Suggestions>
                <div className="w-full px-4 pb-4">
                    <PromptInput globalDrop multiple onSubmit={handleCustomSubmit}>
                        <PromptInputHeader>
                            <PromptInputAttachmentsDisplay />
                        </PromptInputHeader>
                        <PromptInputBody>
                            <PromptInputTextarea onChange={handleTextChange} value={inputValue} />
                        </PromptInputBody>
                        <PromptInputFooter>
                            <PromptInputTools>
                                <PromptInputActionMenu>
                                    <PromptInputActionMenuTrigger />
                                    <PromptInputActionMenuContent>
                                        <PromptInputActionAddAttachments />
                                    </PromptInputActionMenuContent>
                                </PromptInputActionMenu>
                                <SpeechInput
                                    className="shrink-0"
                                    onTranscriptionChange={handleTranscriptionChange}
                                    size="icon-sm"
                                    variant="ghost"
                                />
                                <Tooltip>
                                    <TooltipTrigger asChild>
                                        <PromptInputButton
                                            onClick={toggleKnowledgeBase}
                                            variant={useKnowledgeBase ? "default" : "ghost"}
                                            disabled={knowledgeBaseLoading || !knowledgeBaseAvailable}
                                        >
                                            <DatabaseIcon size={16} />
                                            <span>Knowledge Base</span>
                                        </PromptInputButton>
                                    </TooltipTrigger>
                                    <TooltipContent>
                                        <p>{knowledgeBaseTooltip}</p>
                                    </TooltipContent>
                                </Tooltip>
                            </PromptInputTools>

                            <PromptInputSubmit
                                disabled={isSubmitDisabled}
                                status={isStreaming ? "streaming" : "ready"}
                            />
                        </PromptInputFooter>
                    </PromptInput>
                </div>
            </div>
        </div >
    );
}