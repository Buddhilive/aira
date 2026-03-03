const BACKEND = "http://localhost:8888";

export async function POST(request: Request) {
  const body = await request.json();
  const res = await fetch(`${BACKEND}/api/crawl/`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  const data = await res.json();
  return Response.json(data, { status: res.status });
}
