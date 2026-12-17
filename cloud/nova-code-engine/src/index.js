export default {
  async fetch(request, env) {
    if (request.method === "GET") {
      return Response.json({
        service: "NOVA Cloud Engine",
        status: "online"
      }, {
        headers: { "Cache-Control": "no-store" }
      });
    }

    if (request.method !== "POST") {
      return Response.json({ error: "POST required" }, { status: 405 });
    }

    if (!env.NOVA_APP_TOKEN || !env.ONLINECOMPILER_API_KEY) {
      return Response.json(
        { error: "Service configuration incomplete" },
        { status: 503 }
      );
    }

    if (request.headers.get("X-NOVA-Token") !== env.NOVA_APP_TOKEN) {
      return Response.json({ error: "Unauthorized" }, { status: 401 });
    }

    const contentLength = Number(request.headers.get("Content-Length") || 0);
    if (contentLength > 200000) {
      return Response.json({ error: "Request too large" }, { status: 413 });
    }

    let raw;
    let data;

    try {
      raw = await request.text();

      if (new TextEncoder().encode(raw).byteLength > 200000) {
        return Response.json({ error: "Request too large" }, { status: 413 });
      }

      data = JSON.parse(raw);
    } catch {
      return Response.json({ error: "Invalid JSON" }, { status: 400 });
    }

    if (!data || typeof data !== "object" || Array.isArray(data)) {
      return Response.json({ error: "Invalid request" }, { status: 400 });
    }

    if (
      typeof data.code !== "string" ||
      data.code.trim().length === 0 ||
      data.code.length > 100000
    ) {
      return Response.json({ error: "Invalid code" }, { status: 400 });
    }

    const compiler = data.compiler || "python-3.14";

    if (compiler !== "python-3.14") {
      return Response.json({ error: "Language not enabled" }, { status: 400 });
    }

    if (data.input !== undefined && typeof data.input !== "string") {
      return Response.json({ error: "Invalid input" }, { status: 400 });
    }

    const input = typeof data.input === "string"
      ? data.input.slice(0, 65536)
      : "";

    try {
      const response = await fetch(
        "https://" + "api.onlinecompiler.io" + "/api/run-code-sync/",
        {
          method: "POST",
          headers: {
            "Authorization": env.ONLINECOMPILER_API_KEY,
            "Content-Type": "application/json"
          },
          body: JSON.stringify({
            compiler,
            code: data.code,
            input,
            time_limit: 10
          }),
          signal: AbortSignal.timeout(20000)
        }
      );

      return new Response(response.body, {
        status: response.status,
        headers: {
          "Content-Type": response.headers.get("Content-Type") || "application/json",
          "Cache-Control": "no-store"
        }
      });
    } catch {
      return Response.json(
        { error: "Execution service unavailable" },
        { status: 502 }
      );
    }
  }
};
