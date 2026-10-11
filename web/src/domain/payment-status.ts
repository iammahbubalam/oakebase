/** What a payment-status list filter offers, and how it reaches the backend (a repeatable `paymentStatus` parameter). */
export const PAYMENT_STATUSES = ["UNPAID", "PARTIALLY_PAID", "PAID"] as const;
export type PaymentStatusFilter = (typeof PAYMENT_STATUSES)[number];

export const PAYMENT_STATUS_OPTIONS: readonly { value: PaymentStatusFilter; label: string }[] = [
  { value: "UNPAID", label: "Unpaid" },
  { value: "PARTIALLY_PAID", label: "Partly paid" },
  { value: "PAID", label: "Paid" },
];

/** The backend takes a list; the filter holds one choice. */
export function paymentStatusQuery(
  value: PaymentStatusFilter | undefined,
): PaymentStatusFilter[] | undefined {
  return value ? [value] : undefined;
}
