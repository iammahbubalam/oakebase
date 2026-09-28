/**
 * A quantity as the user reads it: the backend's six decimals without the trailing zeros, Indian
 * grouping, the unit's code after it — `"2.500000"`, `"kg"` → `2.5 kg`. Exact (formats the string).
 */
const format = new Intl.NumberFormat("en-IN", { maximumFractionDigits: 6 });

export function formatQuantity(quantity: string, unit?: string | null): string {
  const text = format.format(quantity as unknown as number); // Intl accepts a decimal string exactly
  return unit ? `${text} ${unit}` : text;
}
