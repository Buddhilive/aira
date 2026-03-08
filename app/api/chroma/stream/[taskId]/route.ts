export const dynamic = "force-dynamic";

const BACKEND = "http://localhost:8888";

export async function GET(
  _request: Request,
  { params }: { params: Promise<{ taskId: string }> }
) {
  const { taskId } = await params;

  const backendRes = await fetch(`${BACKEND}/api/chroma/stream/${taskId}`, {
    headers: { Accept: "text/event-stream" },
  });

  if (!backendRes.ok || !backendRes.body) {
    return Response.json(
      { error: "Failed to connect to stream" },
      { status: backendRes.status }
    );
  }

  const stream = new ReadableStream({
    async start(controller) {
      const reader = backendRes.body!.getReader();
      try {
        while (true) {
          const { done, value } = await reader.read();
          if (done) break;
          controller.enqueue(value);
        }
      } catch {
        // Stream closed by client
      } finally {
        controller.close();
      }
    },
  });

  return new Response(stream, {
    headers: {
      "Content-Type": "text/event-stream",
      "Cache-Control": "no-cache",
      Connection: "keep-alive",
    },
  });
}
