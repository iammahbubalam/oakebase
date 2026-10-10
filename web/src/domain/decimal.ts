/**
 * Exact decimal arithmetic for money and quantities (ADR-018). The backend sends them as decimal
 * strings (`"375.0000"`); a JavaScript `number` cannot hold `0.1` exactly, so live totals are done
 * on scaled `BigInt`s and turned back into strings. No `number` anywhere.
 */

/** `NUMERIC(19,4)` money, `NUMERIC(19,6)` quantity — the backend's own scales. */
export const MONEY_SCALE = 4;
export const QUANTITY_SCALE = 6;

const DECIMAL = /^(-?)(\d+)(?:\.(\d+))?$/;

/** `"12.5"` at scale 4 → `125000n`. Throws on anything that is not a plain decimal or has too many decimals. */
export function parseDecimal(value: string, scale: number): bigint {
  const match = DECIMAL.exec(value.trim());
  if (!match) throw new RangeError(`not a decimal: "${value}"`);
  const [, sign, whole, fraction = ""] = match;
  if (fraction.length > scale) {
    const extra = fraction.slice(scale);
    if (/[^0]/.test(extra)) throw new RangeError(`more than ${scale} decimals: "${value}"`);
  }
  const digits = BigInt(whole! + fraction.slice(0, scale).padEnd(scale, "0"));
  return sign === "-" ? -digits : digits;
}

/** `125000n` at scale 4 → `"12.5000"` — the backend's own notation, full scale. */
export function formatDecimal(value: bigint, scale: number): string {
  const negative = value < 0n;
  const digits = (negative ? -value : value).toString().padStart(scale + 1, "0");
  const whole = digits.slice(0, digits.length - scale);
  const fraction = digits.slice(digits.length - scale);
  return `${negative ? "-" : ""}${whole}${scale > 0 ? `.${fraction}` : ""}`;
}

export function addDecimals(a: string, b: string, scale: number): string {
  return formatDecimal(parseDecimal(a, scale) + parseDecimal(b, scale), scale);
}

/** `"10.500000"` → `"10.5"`, `"2.000000"` → `"2"`: how a decimal reads in an input. Exact (text only). */
export function trimDecimal(value: string): string {
  return value.includes(".") ? value.replace(/\.?0+$/, "") : value;
}

/** Exact sum of any number of decimals (`[]` → zero). */
export function sumDecimals(values: readonly string[], scale: number): string {
  return formatDecimal(
    values.reduce((total, value) => total + parseDecimal(value, scale), 0n),
    scale,
  );
}

export function subtractDecimals(a: string, b: string, scale: number): string {
  return formatDecimal(parseDecimal(a, scale) - parseDecimal(b, scale), scale);
}

export function compareDecimals(a: string, b: string, scale: number): -1 | 0 | 1 {
  const x = parseDecimal(a, scale);
  const y = parseDecimal(b, scale);
  return x < y ? -1 : x > y ? 1 : 0;
}

/**
 * Quantity × unit price → money, rounded half-up at the money scale (what the backend does with
 * `RoundingMode.HALF_UP`): `"2.500000" × "70.0000"` = `"175.0000"`.
 */
export function lineTotal(quantity: string, unitPrice: string): string {
  const product = parseDecimal(quantity, QUANTITY_SCALE) * parseDecimal(unitPrice, MONEY_SCALE);
  const divisor = 10n ** BigInt(QUANTITY_SCALE);
  const half = divisor / 2n;
  const rounded = product >= 0n ? (product + half) / divisor : -((-product + half) / divisor);
  return formatDecimal(rounded, MONEY_SCALE);
}
