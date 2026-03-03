const BACKEND = "http://localhost:8888";

export async function GET(
  _request: Request,
  { params }: { params: Promise<{ dataId: string }> }
) {
  const { dataId } = await params;
  const res = await fetch(`${BACKEND}/api/crawl/data/${dataId}`);
  const data = await res.json();
  return Response.json(data, { status: res.status });
}

export async function DELETE(
  _request: Request,
  { params }: { params: Promise<{ dataId: string }> }
) {
  const { dataId } = await params;
  const res = await fetch(`${BACKEND}/api/crawl/data/${dataId}`, {
    method: "DELETE",
  });
  const data = await res.json();
  return Response.json(data, { status: res.status });
}
