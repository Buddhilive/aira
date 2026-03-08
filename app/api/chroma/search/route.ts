const BACKEND = "http://localhost:8888";

export async function POST(req: Request) {
    try {
        const body = await req.json();

        const res = await fetch(`${BACKEND}/api/chroma/search`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(body),
        });

        const data = await res.json();
        return Response.json(data, { status: res.status });
    } catch (error) {
        return Response.json(
            {
                error: "Failed to connect to knowledge base backend",
                detail: error instanceof Error ? error.message : "Unknown error",
            },
            { status: 503 }
        );
    }
}
