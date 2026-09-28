/**
 * Money as the user reads it (ADR-018): Indian digit grouping (lakh/crore), two decimals, the
 * currency symbol — `৳1,23,456.50`. The backend's decimal **string** goes straight to `Intl`, which
 * formats strings exactly, so no amount ever passes through a floating-point `number` (rule H7).
 */
const formatters = new Map<string, Intl.NumberFormat>();

function formatter(currency: string | null): Intl.NumberFormat {
  const key = currency ?? "";
  let f = formatters.get(key);
  if (!f) {
    f = new Intl.NumberFormat("en-IN", {
      ...(currency ? { style: "currency", currency, currencyDisplay: "narrowSymbol" } : {}),
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    });
    formatters.set(key, f);
  }
  return f;
}

/**
 * `"123456.5000"`, `"BDT"` → `৳1,23,456.50`. With `currency` null (unknown, e.g. backend gap
 * Q-B11) the number is shown without a symbol rather than a guessed one.
 */
export function formatMoney(amount: string, currency: string | null): string {
  return formatter(currency).format(amount as unknown as number); // Intl accepts a decimal string exactly
}

/** For table columns, where the currency is in the header: `1,23,456.50`. */
export function formatAmount(amount: string): string {
  return formatter(null).format(amount as unknown as number);
}
