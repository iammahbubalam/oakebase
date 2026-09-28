/**
 * A business code — product `MILK-1L`, category `DAIRY`, unit `CRATE` — the backend's `Code` type
 * (`shared/Code.java`): letters, digits, `-` and `_`, starting with a letter or digit, at most 20,
 * upper-cased by the backend. Codes appear in document numbers and are **immutable** once saved.
 */
export const CODE_MAX_LENGTH = 20;

/** Case-insensitive here; the backend upper-cases, and so does `normalizeCode`. */
export const CODE_PATTERN = /^[A-Za-z0-9][A-Za-z0-9_-]*$/;

export const CODE_RULE_MESSAGE = "Letters, digits, - and _ only, starting with a letter or digit.";

export function normalizeCode(value: string): string {
  return value.trim().toUpperCase();
}
