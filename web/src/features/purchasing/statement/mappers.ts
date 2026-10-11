import type { Route } from "next";
import type { components } from "@/generated/schema";
import { orgPath } from "@/lib/url/org-path";

export type SupplierStatementLine = components["schemas"]["SupplierStatementLineResponse"];

/** The `documentType` values the supplier statement carries (anything else is shown as-is, with no link). */
export const STATEMENT_DOC = {
  invoice: "SUPPLIER_INVOICE",
  directPurchase: "DIRECT_PURCHASE",
  payment: "PAYMENT",
  reversal: "REVERSAL",
} as const;

export const STATEMENT_DOC_LABELS: Record<string, string> = {
  [STATEMENT_DOC.invoice]: "Supplier invoice",
  [STATEMENT_DOC.directPurchase]: "Direct purchase",
  [STATEMENT_DOC.payment]: "Supplier payment",
  [STATEMENT_DOC.reversal]: "Reversal",
};

export type SupplierStatementRow = {
  occurredAt: string;
  documentType: string;
  documentLabel: string;
  documentId: string;
  reference: string;
  amount: string;
  amountOutstanding: string | null;
  settledDocumentType: string | null;
  settledDocumentId: string | null;
  /** A payment: it reduces what is owed to the supplier. */
  isSettlement: boolean;
  runningBalance: string;
  href: (orgSlug: string) => Route | null;
};

export function getStatementDocumentHref(
  orgSlug: string,
  documentType: string,
  documentId: string,
): Route | null {
  switch (documentType) {
    case STATEMENT_DOC.invoice:
      return orgPath(orgSlug, `/purchasing/invoices/${documentId}`);
    case STATEMENT_DOC.directPurchase:
      return orgPath(orgSlug, `/purchasing/direct/${documentId}`);
    case STATEMENT_DOC.payment:
      return orgPath(orgSlug, `/purchasing/payments/${documentId}`);
    default:
      return null;
  }
}

export function toSupplierStatementRow(view: SupplierStatementLine): SupplierStatementRow {
  return {
    occurredAt: view.occurredAt,
    documentType: view.documentType,
    documentLabel: STATEMENT_DOC_LABELS[view.documentType] ?? view.documentType,
    documentId: view.documentId,
    reference: view.reference,
    amount: view.amount,
    amountOutstanding: view.amountOutstanding,
    settledDocumentType: view.settledDocumentType,
    settledDocumentId: view.settledDocumentId,
    isSettlement: view.documentType === STATEMENT_DOC.payment,
    runningBalance: view.runningBalance,
    // A reversal row has no page of its own: it links to the document it reversed (when the backend names it).
    href: (orgSlug: string) =>
      view.documentType === STATEMENT_DOC.reversal
        ? view.settledDocumentType && view.settledDocumentId
          ? getStatementDocumentHref(orgSlug, view.settledDocumentType, view.settledDocumentId)
          : null
        : getStatementDocumentHref(orgSlug, view.documentType, view.documentId),
  };
}
