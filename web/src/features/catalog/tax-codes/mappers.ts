import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

/** One tax code as the backend sends it. Global — NBR sets rates for everyone. */
export type TaxCodeView = components["schemas"]["TaxCodeView"];

export type TaxCodeRow = {
  id: string;
  code: string;
  name: string;
  /** Percent, as the backend's decimal string (`"15.00"`). */
  rate: string;
  priceInclusive: boolean;
  status: LifecycleStatus;
  version: number;
  /** Carried through an edit unchanged: the PUT replaces them (accounts are chosen in the VAT phase). */
  inputAccountId: string | null;
  outputAccountId: string | null;
};

export function toTaxCodeRow(view: TaxCodeView): TaxCodeRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    rate: view.rate,
    priceInclusive: view.priceInclusive,
    status: view.status,
    version: view.version,
    inputAccountId: view.inputAccountId,
    outputAccountId: view.outputAccountId,
  };
}

/** `"15.00"` → `15%`, `"7.50"` → `7.5%`. */
export function formatRate(rate: string): string {
  return `${rate.includes(".") ? rate.replace(/\.?0+$/, "") : rate}%`;
}
