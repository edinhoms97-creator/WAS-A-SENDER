import {
  isPlanCode,
  isProductCode,
  type PlanCode,
  type ProductCode,
} from "../_shared/license.ts";

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Cache-Control": "no-store",
};

function json(status: number, body: Record<string, unknown>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...CORS, "Content-Type": "application/json; charset=utf-8" },
  });
}

async function rpc(args: Record<string, unknown>): Promise<Record<string, unknown>> {
  const projectUrl = Deno.env.get("SUPABASE_URL");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!projectUrl || !serviceKey) throw new Error("server_config");
  const response = await fetch(`${projectUrl.replace(/\/$/, "")}/rest/v1/rpc/validate_license`, {
    method: "POST",
    headers: {
      "apikey": serviceKey,
      "Authorization": `Bearer ${serviceKey}`,
      "Content-Type": "application/json",
      "Accept": "application/json",
    },
    body: JSON.stringify(args),
  });
  if (!response.ok) {
    await response.body?.cancel();
    throw new Error("database_error");
  }
  const result = await response.json();
  if (!result || typeof result !== "object" || Array.isArray(result)) throw new Error("database_response");
  return result as Record<string, unknown>;
}

Deno.serve(async (request: Request) => {
  if (request.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (request.method !== "POST") return json(405, { error: "method_not_allowed" });

  try {
    const body = await request.json();
    if (!body || typeof body !== "object" || Array.isArray(body)) return json(400, { error: "invalid_request" });
    const data = body as Record<string, unknown>;
    const keyHash = data.key_hash;
    const planCode = data.plan_code;
    // Omission keeps existing WAS clients working while Macrodiv callers must opt into their product scope.
    const requestedProduct = data.product_code === undefined ? "was" : data.product_code;
    if (typeof keyHash !== "string" || !/^[0-9a-f]{64}$/.test(keyHash)
      || !isPlanCode(planCode) || !isProductCode(requestedProduct)) {
      return json(400, { valid: false, status: "invalid" });
    }

    const productCode: ProductCode = requestedProduct;
    const result = await rpc({
      p_key_hash: keyHash,
      p_plan_code: planCode as PlanCode,
      p_product_code: productCode,
    });
    return json(200, {
      valid: result.valid === true,
      status: typeof result.status === "string" ? result.status : "invalid",
      product_code: typeof result.product_code === "string" ? result.product_code : productCode,
      plan_code: typeof result.plan_code === "string" ? result.plan_code : planCode,
      issued_at: result.issued_at || null,
      activated_at: result.activated_at || null,
      expires_at: result.expires_at || null,
      server_now: result.server_now || new Date().toISOString(),
    });
  } catch (error) {
    console.error("license-check request failed", error instanceof Error ? error.message : "unknown");
    // On server failure the client must fail closed (the user selected online-only validation).
    return json(503, { valid: false, status: "service_unavailable" });
  }
});
