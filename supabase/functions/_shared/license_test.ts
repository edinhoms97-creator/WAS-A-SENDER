import {
  constantTimeEqual,
  formatKey,
  hashNormalizedKey,
  keyPlanCode,
  normalizeKey,
  PLAN_CODES,
  PLANS,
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

Deno.test("key normalization matches the .NET client convention", () => {
  assert(normalizeKey(" was-m1-abcd-1234 ") === "WASM1ABCD1234", "normalization");
  assert(keyPlanCode("was-t7-abcde-fghjk-mnpqr-stuvw") === "T7", "T7 parse");
  assert(keyPlanCode("WAS-M12-ABCDE-FGHJK-MNPQR-STUVW") === "M12", "M12 parse");
  assert(keyPlanCode("WAS-M1-ABCDE-FGHJK-MNPQR-STU") === null, "reject short key");
  assert(keyPlanCode("WAS-M2-ABCDE-FGHJK-MNPQR-STUVW") === null, "reject unknown plan");
});

Deno.test("SHA-256 hashes the normalized key only", async () => {
  const first = await hashNormalizedKey("WAS-M1-ABCDE-FGHJK-MNPQR-STUVW");
  const second = await hashNormalizedKey("wasm1 abcde fghjk mnpqr stuvw");
  assert(first === second, "normalization before digest");
  assert(/^[0-9a-f]{64}$/.test(first), "sha256 representation");
});

Deno.test("constant-time comparator handles equal and unequal values", () => {
  assert(constantTimeEqual("secret-value-1234567890", "secret-value-1234567890"), "equal");
  assert(!constantTimeEqual("secret-value-1234567890", "secret-value-1234567891"), "different content");
  assert(!constantTimeEqual("short", "a longer secret"), "different length");
});
