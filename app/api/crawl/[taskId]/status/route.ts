const BACKEND = "http://localhost:8888";

export async function GET(
  _request: Request,
  { params }: { params: Promise<{ taskId: string }> }
) {
  const { taskId } = await params;
  const res = await fetch(`${BACKEND}/api/crawl/${taskId}/status`);
  const data = await res.json();
  return Response.json(data, { status: res.status });
}
