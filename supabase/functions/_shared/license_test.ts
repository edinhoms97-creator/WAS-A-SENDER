import {
  constantTimeEqual,
  formatKey,
  hashNormalizedKey,
  keyPlanCode,
  normalizeKey,
  PLAN_CODES,
  PLANS,
  PRODUCT_CODES,
  PRODUCTS,
  isProductCode,
} from "./license.ts";

function assert(condition: unknown, message: string): asserts condition {
  if (!condition) throw new Error(message);
}

Deno.test("all plans have unique, parseable prefixes and fixed validity", () => {
  const expected: Record<string, [number, number]> = {
    T7: [7, 0], M1: [0, 1], M3: [0, 3], M6: [0, 6], M12: [0, 12],
  };
  assert(PLAN_CODES.length === 5, "expected five plans");
  const keys = new Set<string>();
  for (const code of PLAN_CODES) {
    const bytes = new Uint8Array(20);
    bytes.fill(31);
    const key = formatKey(code, bytes);
    assert(key.startsWith(PLANS[code].prefix), `${code} prefix`);
    assert(keyPlanCode(key) === code, `${code} parsing`);
    assert(!keys.has(key), "test fixture expected unique prefix per plan");
    keys.add(key);
    const spec = PLANS[code];
    assert(spec.durationDays === expected[code][0], `${code} day duration`);
    assert(spec.durationMonths === expected[code][1], `${code} month duration`);
  }
});

Deno.test("product-scoped key formats preserve WAS and add Macrodiv plans", () => {
  const expected: Record<string, string> = { was: "WAS-", macrodiv: "MCR-" };
  assert(PRODUCT_CODES.length === 2, "expected WAS and Macrodiv products");
  for (const productCode of PRODUCT_CODES) {
    assert(isProductCode(productCode), `${productCode} product code`);
    for (const code of PLAN_CODES) {
      const bytes = new Uint8Array(20);
      bytes.fill(31);
      const key = formatKey(code, bytes, productCode);
      assert(key.startsWith(`${expected[productCode]}${code}-`), `${productCode}/${code} prefix`);
      assert(keyPlanCode(key, productCode) === code, `${productCode}/${code} parses in its product`);
      assert(keyPlanCode(key, productCode === "was" ? "macrodiv" : "was") === null,
        `${productCode}/${code} is rejected by the other product`);
    }
  }
  assert(PRODUCTS.was.label === "WAS A SENDER", "WAS display name");
  assert(PRODUCTS.macrodiv.label === "MACRODIV", "Macrodiv display name");
  assert(!isProductCode("unknown"), "unknown product rejected");
});

Deno.test("key normalization matches the .NET client convention", () => {
  assert(normalizeKey(" was-m1-abcd-1234 ") === "WASM1ABCD1234", "normalization");
  assert(keyPlanCode("was-t7-abcde-fghjk-mnpqr-stuvw") === "T7", "T7 parse");
  assert(keyPlanCode("WAS-M12-ABCDE-FGHJK-MNPQR-STUVW") === "M12", "M12 parse");
  assert(keyPlanCode("WAS-M1-ABCDE-FGHJK-MNPQR-STU") === null, "reject short key");
  assert(keyPlanCode("WAS-M2-ABCDE-FGHJK-MNPQR-STUVW") === null, "reject unknown plan");
  assert(keyPlanCode("MCR-M1-ABCDE-FGHJK-MNPQR-STUVW", "macrodiv") === "M1", "MCR key parses");
  assert(keyPlanCode("MCR-M1-ABCDE-FGHJK-MNPQR-STUVW") === null, "MCR is not a WAS key");
  assert(keyPlanCode("WAS-M1-ABCDE-FGHJK-MNPQR-STUVW", "macrodiv") === null, "WAS is not a Macrodiv key");
});

Deno.test("SHA-256 hashes the normalized key only", async () => {
  const first = await hashNormalizedKey("WAS-M1-ABCDE-FGHJK-MNPQR-STUVW");
  const second = await hashNormalizedKey("wasm1 abcde fghjk mnpqr stuvw");
  assert(first === second, "normalization before digest");
  assert(/^[0-9a-f]{64}$/.test(first), "sha256 representation");
  const macrodivHash = await hashNormalizedKey("MCR-M1-ABCDE-FGHJK-MNPQR-STUVW");
  assert(macrodivHash === "04693de0fff4a4090fac1274951ae4b623ca1f3cc69117db021f5328aab7ac1b",
    "MCR key uses SHA-256 of the normalized product/plan prefix and payload");
});

Deno.test("constant-time comparator handles equal and unequal values", () => {
  assert(constantTimeEqual("secret-value-1234567890", "secret-value-1234567890"), "equal");
  assert(!constantTimeEqual("secret-value-1234567890", "secret-value-1234567891"), "different content");
  assert(!constantTimeEqual("short", "a longer secret"), "different length");
});
