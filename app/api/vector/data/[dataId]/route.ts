const BACKEND = "http://localhost:8888";

export async function DELETE(
  _request: Request,
  { params }: { params: Promise<{ dataId: string }> }
) {
  const { dataId } = await params;
  const res = await fetch(`${BACKEND}/api/vector/data/${dataId}`, {
    method: "DELETE",
  });
  const data = await res.json();
  return Response.json(data, { status: res.status });
}
