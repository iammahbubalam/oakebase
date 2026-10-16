/**
 * What a place can be used for — the backend's capability codes (`HOLD_STOCK`, `SELL`, `RECEIVE`) in the business's words.
 * Behaviour keys on these codes, never on a location type's name (backend rule 20). A code this list does not know (a later
 * backend) is still shown, by its own name, and kept when the place is saved.
 */
export const CAPABILITIES = [
  {
    code: "HOLD_STOCK",
    label: "Holds stock",
    hint: "Stock can arrive here and be counted, adjusted and moved. Stock can always leave.",
  },
  { code: "SELL", label: "Sells", hint: "Orders and quick sales can be taken here." },
  {
    code: "RECEIVE",
    label: "Receives goods",
    hint: "Goods receipts and direct purchases can be booked here.",
  },
] as const;

export type CapabilityOption = { code: string; label: string; hint?: string };

/** `HOLD_STOCK` → "Holds stock"; an unknown code → "Some new thing" made readable. */
export function capabilityLabel(code: string): string {
  const known = CAPABILITIES.find((c) => c.code === code);
  if (known) return known.label;
  const words = code.toLowerCase().replaceAll("_", " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** The switches a form shows: every known capability, plus any unknown one the record already carries (so saving never drops it). */
export function capabilityOptions(present: readonly string[] = []): CapabilityOption[] {
  const known = new Set<string>(CAPABILITIES.map((c) => c.code));
  const extra = present
    .filter((code) => !known.has(code))
    .map((code) => ({ code, label: capabilityLabel(code) }));
  return [...CAPABILITIES, ...extra];
}

export function isKnownCapability(code: string): code is (typeof CAPABILITIES)[number]["code"] {
  return CAPABILITIES.some((c) => c.code === code);
}
