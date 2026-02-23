import OpenAI from "openai";

/**
 * OpenAI SDK client configured to point at the FastAPI backend's
 * OpenAI-compatible /v1/chat/completions endpoint.
 *
 * Server-side only — do not import in client components.
 */
export const medgemma = new OpenAI({
  baseURL: `${process.env.NEXT_PUBLIC_API_URL}/v1`,
  apiKey: process.env.MEDGEMMA_API_KEY ?? "dev-local-key",
});
