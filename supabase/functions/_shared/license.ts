export const PLANS = {
  T7: { prefix: "WAS-T7-", durationDays: 7, durationMonths: 0, label: "Teste por 7 dias" },
  M1: { prefix: "WAS-M1-", durationDays: 0, durationMonths: 1, label: "1 mês" },
  M3: { prefix: "WAS-M3-", durationDays: 0, durationMonths: 3, label: "3 meses" },
  M6: { prefix: "WAS-M6-", durationDays: 0, durationMonths: 6, label: "6 meses" },
  M12: { prefix: "WAS-M12-", durationDays: 0, durationMonths: 12, label: "12 meses" },
} as const;

export type PlanCode = keyof typeof PLANS;
export const PLAN_CODES = Object.keys(PLANS) as PlanCode[];
const KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

export function isPlanCode(value: unknown): value is PlanCode {
  return typeof value === "string" && Object.prototype.hasOwnProperty.call(PLANS, value);
}

export function normalizeKey(value: string): string {
  return value.trim().toUpperCase().replace(/[\s-]/g, "");
}

export function keyPlanCode(value: string): PlanCode | null {
  const normalized = normalizeKey(value);
  for (const code of PLAN_CODES) {
    const prefix = normalizeKey(PLANS[code].prefix);
    if (normalized.startsWith(prefix) && normalized.length === prefix.length + 20) {
      const payload = normalized.slice(prefix.length);
      if ([...payload].every((ch) => KEY_ALPHABET.includes(ch))) return code;
    }
  }
  return null;
}

export function formatKey(code: PlanCode, randomBytes: Uint8Array): string {
  if (randomBytes.length < 20) throw new Error("At least 20 random bytes are required.");
  const chars = Array.from(randomBytes.slice(0, 20), (b) => KEY_ALPHABET[b & 31]);
  const groups = [0, 1, 2, 3].map((i) => chars.slice(i * 5, i * 5 + 5).join(""));
  return `${PLANS[code].prefix}${groups.join("-")}`;
}

export async function hashNormalizedKey(value: string): Promise<string> {
  const normalized = normalizeKey(value);
  const data = new TextEncoder().encode(normalized);
  const digest = await crypto.subtle.digest("SHA-256", data);
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, "0")).join("");
}

export function constantTimeEqual(a: string, b: string): boolean {
  let difference = a.length ^ b.length;
  const length = Math.max(a.length, b.length);
  for (let i = 0; i < length; i++) {
    difference |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
  }
  return difference === 0;
}
