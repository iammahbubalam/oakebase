import type { Route } from "next";
import type { StatementRow } from "@/components/patterns/statement-table";
import type { components } from "@/generated/schema";
import { orgPath } from "@/lib/url/org-path";

export type CustomerStatementLine = components["schemas"]["CustomerStatementLineResponse"];

const LABELS: Record<string, string> = {
  SALES_INVOICE: "Sales invoice",
  RECEIPT: "Customer receipt",
  REVERSAL: "Reversal",
};

/** Where a statement line's document lives; `null` for a type this screen does not know. */
/** The `documentType` values the customer statement links (anything else is shown as-is, with no link). */
export const CUSTOMER_STATEMENT_DOC = {
  invoice: "SALES_INVOICE",
  receipt: "RECEIPT",
  reversal: "REVERSAL",
} as const;

export function customerStatementHref(
  orgSlug: string,
  documentType: string,
  documentId: string,
): Route | null {
  switch (documentType) {
    case CUSTOMER_STATEMENT_DOC.invoice:
      return orgPath(orgSlug, `/sales/invoices/${documentId}`);
    case CUSTOMER_STATEMENT_DOC.receipt:
      return orgPath(orgSlug, `/sales/receipts/${documentId}`);
    default:
      return null;
  }
}

/** One backend line as the shared statement table shows it. A receipt reduces what the customer owes. */
export function toCustomerStatementRow(view: CustomerStatementLine, orgSlug: string): StatementRow {
  return {
    occurredAt: view.occurredAt,
    documentLabel: LABELS[view.documentType] ?? view.documentType,
    reference: view.reference,
    // A reversal row has no page of its own: it links to the document it reversed (when the backend names it).
    href:
      view.documentType === CUSTOMER_STATEMENT_DOC.reversal
        ? view.settledDocumentType && view.settledDocumentId
          ? customerStatementHref(orgSlug, view.settledDocumentType, view.settledDocumentId)
          : null
        : customerStatementHref(orgSlug, view.documentType, view.documentId),
    amount: view.amount,
    amountOutstanding: view.amountOutstanding,
    isSettlement: view.documentType === CUSTOMER_STATEMENT_DOC.receipt,
    runningBalance: view.runningBalance,
  };
}
