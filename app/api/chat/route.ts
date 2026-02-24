/**
 * /api/chat — Next.js API Route (Proxy to FastAPI)
 *
 * Forwards chat requests from the AI SDK to the FastAPI backend's
 * OpenAI-compatible /v1/chat/completions endpoint. Handles streaming
 * SSE responses and passes them back to the client.
 */

import { type NextRequest } from "next/server";

const API_URL =
    process.env.NEXT_PUBLIC_API_URL || "http://127.0.0.1:8888";

export async function POST(request: NextRequest) {
    try {
        const body = await request.json();

        // Forward the authorization header if present
        const headers: Record<string, string> = {
            "Content-Type": "application/json",
        };

        const authHeader = request.headers.get("Authorization");
        if (authHeader) {
            headers["Authorization"] = authHeader;
        }

        const outgoingBody = {
            model: body.model || "medgemma-27b",
            // Vercel AI SDK sends extra fields (id, parts, toolInvocations).
            // We must strip them and keep only exactly what the Python backend BaseModel expects: role, content.
            messages: (body.messages || []).map((m: any) => ({
                role: m.role,
                // AI SDK v6 often sends parts or other formats, ensure it resolves to a string
                content: typeof m.content === 'string' ? m.content : JSON.stringify(m.content)
            })),
            stream: true,
            temperature: body.temperature ?? 0.3,
            max_tokens: body.max_tokens ?? 2048,
        };
        console.log("[API /chat] Proxy sending payload:", JSON.stringify(outgoingBody));

        // Forward to FastAPI backend
        const response = await fetch(`${API_URL}/v1/chat/completions`, {
            method: "POST",
            headers,
            body: JSON.stringify(outgoingBody),
        });

        if (!response.ok) {
            const errorText = await response.text();
            console.error(`[API /chat] FastAPI returned ${response.status}:`, errorText);
            return new Response(
                JSON.stringify({ error: errorText }),
                {
                    status: response.status,
                    headers: { "Content-Type": "application/json" },
                }
            );
        }

        // Stream the SSE response back to the client
        return new Response(response.body, {
            status: 200,
            headers: {
                "Content-Type": "text/event-stream",
                "Cache-Control": "no-cache",
                Connection: "keep-alive",
                "X-Accel-Buffering": "no",
            },
        });
    } catch (error) {
        console.error("[API /chat] Proxy error:", error);
        return new Response(
            JSON.stringify({
                error: "Failed to connect to the backend service.",
            }),
            {
                status: 502,
                headers: { "Content-Type": "application/json" },
            }
        );
    }
}
