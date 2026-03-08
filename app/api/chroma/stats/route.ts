const BACKEND = "http://localhost:8888";

export async function GET() {
  const res = await fetch(`${BACKEND}/api/chroma/stats`, {
    cache: "no-store",
  });
  const data = await res.json();
  return Response.json(data, { status: res.status });
}
