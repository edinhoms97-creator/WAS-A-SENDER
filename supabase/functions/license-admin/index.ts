import {
  constantTimeEqual,
  formatKey,
  hashNormalizedKey,
  isPlanCode,
  isProductCode,
  keyPlanCode,
  type PlanCode,
  type ProductCode,
  PLANS,
} from "../_shared/license.ts";

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-license-admin-token",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Cache-Control": "no-store",
};

function json(status: number, body: Record<string, unknown>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...CORS, "Content-Type": "application/json; charset=utf-8" },
  });
}

function planLabel(code: PlanCode): string {
  return PLANS[code].label;
}

async function rpc(name: string, args: Record<string, unknown>): Promise<Record<string, unknown>> {
  const projectUrl = Deno.env.get("SUPABASE_URL");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!projectUrl || !serviceKey) throw new Error("server_config");
  const response = await fetch(`${projectUrl.replace(/\/$/, "")}/rest/v1/rpc/${name}`, {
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
    // Deliberately don't include the database response (or key hash) in logs/output.
    await response.body?.cancel();
    throw new Error("database_error");
  }
  const result = await response.json();
  if (!result || typeof result !== "object" || Array.isArray(result)) throw new Error("database_response");
  return result as Record<string, unknown>;
}

async function issue(code: PlanCode, productCode: ProductCode): Promise<Record<string, unknown>> {
  // 20 bytes -> 100 bits from a cryptographically secure RNG (20 Crockford base32 symbols).
  // The unique index is the final collision guard; collisions are astronomically unlikely.
  const bytes = crypto.getRandomValues(new Uint8Array(20));
  const key = formatKey(code, bytes, productCode);
  if (keyPlanCode(key, productCode) !== code) throw new Error("key_format");
  const keyHash = await hashNormalizedKey(key);
  const procedure = productCode === "macrodiv" ? "issue_license_macrodiv" : "issue_license";
  const stored = await rpc(procedure, { p_key_hash: keyHash, p_plan_code: code });
  if (stored.product_code !== productCode) throw new Error("product_scope_mismatch");
  return {
    key,
    product_code: stored.product_code,
    plan_code: code,
    plan_label: planLabel(code),
    status: String(stored.status || "issued"),
    issued_at: stored.issued_at || null,
    activated_at: null,
    expires_at: null,
    expiration_policy: "first_activation",
  };
}

Deno.serve(async (request: Request) => {
  if (request.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (request.method !== "POST") return json(405, { error: "method_not_allowed" });

  const expected = Deno.env.get("LICENSE_ADMIN_TOKEN") || "";
  const supplied = request.headers.get("x-license-admin-token") || "";
  if (expected.length < 32 || !constantTimeEqual(expected, supplied)) {
    return json(401, { error: "unauthorized" });
  }

  try {
    const body = await request.json();
    if (!body || typeof body !== "object" || Array.isArray(body)) return json(400, { error: "invalid_request" });
    const data = body as Record<string, unknown>;
    const action = String(data.action || "");
    // Older Keygen clients omit the field; they remain explicitly scoped to the legacy WAS product.
    const requestedProduct = data.product_code === undefined ? "was" : data.product_code;
    if (!isProductCode(requestedProduct)) return json(400, { error: "invalid_product" });

    if (action === "issue") {
      const code = data.plan_code;
      if (!isPlanCode(code)) return json(400, { error: "invalid_plan" });
      return json(201, await issue(code, requestedProduct));
    }

    if (action === "revoke") {
      const keyHash = data.key_hash;
      if (typeof keyHash !== "string" || !/^[0-9a-f]{64}$/.test(keyHash)) {
        return json(400, { error: "invalid_request" });
      }
      const procedure = requestedProduct === "macrodiv" ? "revoke_license_macrodiv" : "revoke_license";
      const result = await rpc(procedure, { p_key_hash: keyHash });
      const ok = result.ok === true;
      if (result.product_code !== requestedProduct) throw new Error("product_scope_mismatch");
      return json(ok ? 200 : 404, {
        ok,
        product_code: result.product_code,
        status: result.status || "not_found",
      });
    }

    return json(400, { error: "invalid_action" });
  } catch (error) {
    // Avoid logging request bodies, license keys, hashes, or the admin token.
    console.error("license-admin request failed", error instanceof Error ? error.message : "unknown");
    return json(500, { error: "license_service_error" });
  }
});
