export default {
  async fetch(request, env) {
    if (request.method !== "POST") {
      return Response.json({error:"POST required"}, {status:405});
    }

    if (request.headers.get("X-NOVA-Token") !== env.NOVA_APP_TOKEN) {
      return Response.json({error:"Unauthorized"}, {status:401});
    }

    let data;
    try {
      data = await request.json();
    } catch {
      return Response.json({error:"Invalid JSON"}, {status:400});
    }

    if (typeof data.code !== "string" ||
        data.code.length === 0 || data.code.length > 100000) {
      return Response.json({error:"Invalid code"}, {status:400});
    }

    const compiler = data.compiler || "python-3.14";
    const allowed = ["python-3.14"];

    if (!allowed.includes(compiler)) {
      return Response.json({error:"Language not enabled"}, {status:400});
    }

    try {
      const response = await fetch(
        "https://api.onlinecompiler.io/api/run-code-sync/",
        {
          method:"POST",
          headers:{
            "Authorization":env.ONLINECOMPILER_API_KEY,
            "Content-Type":"application/json"
          },
          body:JSON.stringify({
            compiler,
            code:data.code,
            input:typeof data.input === "string" ? data.input.slice(0,65536) : "",
            time_limit:10
          })
        }
      );

      return new Response(response.body, {
        status:response.status,
        headers:{"Content-Type":"application/json"}
      });
    } catch {
      return Response.json({error:"Execution service unavailable"}, {status:502});
    }
  }
};
