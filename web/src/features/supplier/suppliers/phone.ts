const SEPARATORS = /[\s\-.()]/g;
const VALID = /^\+?[0-9]{6,15}$/;

export function normalizePhone(raw: string): string | null {
  const normalized = raw.trim().replace(SEPARATORS, "");
  if (!normalized) return null;
  return VALID.test(normalized) ? normalized : null;
}

export function isValidPhone(raw: string): boolean {
  return raw.trim() === "" || normalizePhone(raw) !== null;
}
