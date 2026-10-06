import type { Route } from "next";
import type { components } from "@/generated/schema";
import { orgPath } from "@/lib/url/org-path";

export type SupplierStatementLine = components["schemas"]["SupplierStatementLineResponse"];

export const STATEMENT_DOC_LABELS: Record<string, string> = {
  SUPPLIER_INVOICE: "Supplier invoice",
  DIRECT_PURCHASE: "Direct purchase",
  SUPPLIER_PAYMENT: "Supplier payment",
  PAYMENT: "Supplier payment",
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
  href: (orgSlug: string) => Route | null;
};

export function getStatementDocumentHref(
  orgSlug: string,
  documentType: string,
  documentId: string,
): Route | null {
  switch (documentType) {
    case "SUPPLIER_INVOICE":
      return orgPath(orgSlug, `/purchasing/invoices/${documentId}`);
    case "DIRECT_PURCHASE":
      return orgPath(orgSlug, `/purchasing/direct/${documentId}`);
    case "SUPPLIER_PAYMENT":
    case "PAYMENT":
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
    href: (orgSlug: string) => getStatementDocumentHref(orgSlug, view.documentType, view.documentId),
  };
}
