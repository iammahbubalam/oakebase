import { formatMoney } from "@/domain/money";

/**
 * An amount from the backend, formatted exactly (`৳1,23,456.50`). The currency code is spelled out
 * for screen readers, which may read the symbol badly or not at all.
 */
export function MoneyText({ amount, currency }: { amount: string; currency: string | null }) {
  return (
    <data value={amount} className="tabular-nums">
      <span aria-hidden>{formatMoney(amount, currency)}</span>
      <span className="sr-only">
        {formatMoney(amount, null)} {currency ?? ""}
      </span>
    </data>
  );
}
