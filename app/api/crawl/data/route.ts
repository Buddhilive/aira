const BACKEND = "http://localhost:8888";

export async function GET(request: Request) {
  const { searchParams } = new URL(request.url);
  const skip = searchParams.get("skip") ?? "0";
  const limit = searchParams.get("limit") ?? "50";
  const res = await fetch(`${BACKEND}/api/crawl/data?skip=${skip}&limit=${limit}`);
  const data = await res.json();
  return Response.json(data, { status: res.status });
}
