const BACKEND = "http://localhost:8888";

export async function DELETE() {
  const res = await fetch(`${BACKEND}/api/chroma/data`, {
    method: "DELETE",
  });
  const data = await res.json();
  return Response.json(data, { status: res.status });
}
