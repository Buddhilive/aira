const BACKEND = "http://localhost:8888";

export async function POST(
  _request: Request,
  { params }: { params: Promise<{ dataId: string }> }
) {
  const { dataId } = await params;
  const res = await fetch(`${BACKEND}/api/vector/embed/${dataId}`, {
    method: "POST",
  });
  const data = await res.json();
  return Response.json(data, { status: res.status });
}
