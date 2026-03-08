const BACKEND = "http://localhost:8888";

export const maxDuration = 600;

export async function POST(request: Request) {
  const contentType = request.headers.get("content-type") || "";

  const backendRes = await fetch(`${BACKEND}/api/chroma/upload`, {
    method: "POST",
    headers: { "Content-Type": contentType },
    body: request.body,
    // @ts-expect-error -- Node fetch supports duplex for streaming request bodies
    duplex: "half",
  });

  const data = await backendRes.json();
  return Response.json(data, { status: backendRes.status });
}
