/** What a "has it been invoiced?" list filter offers (deliveries, goods receipts), and how it reaches the backend. */
export const INVOICE_STATUS_FILTERS = ["NOT_INVOICED", "PARTIALLY_INVOICED", "INVOICED"] as const;
export type InvoiceStatusFilter = (typeof INVOICE_STATUS_FILTERS)[number];

export const INVOICE_STATUS_OPTIONS: readonly { value: InvoiceStatusFilter; label: string }[] = [
  { value: "NOT_INVOICED", label: "Not invoiced yet" },
  { value: "PARTIALLY_INVOICED", label: "Partly invoiced" },
  { value: "INVOICED", label: "Invoiced" },
];

/** The backend takes a list; the filter holds one choice. */
export function invoiceStatusQuery(
  value: InvoiceStatusFilter | undefined,
): InvoiceStatusFilter[] | undefined {
  return value ? [value] : undefined;
}
