import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";
import type { CustomerSource, CustomerStage, PriceCategory } from "./stage";

/** One customer as the backend sends it — generated from the OpenAPI spec, never re-declared. */
export type CustomerView = components["schemas"]["CustomerView"];

/** One customer as the list shows it. */
export type CustomerRow = {
  id: string;
  code: string;
  name: string;
  phone: string | null;
  stage: CustomerStage;
  priceCategory: PriceCategory | null;
  status: LifecycleStatus;
};

export function toCustomerRow(view: CustomerView): CustomerRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    phone: view.phone,
    stage: view.stage,
    priceCategory: view.priceCategory,
    status: view.status,
  };
}

/** One customer as the detail page shows it (and the edit form starts from). */
export type CustomerDetail = {
  id: string;
  code: string;
  name: string;
  legalName: string | null;
  bin: string | null;
  phone: string | null;
  stage: CustomerStage;
  source: CustomerSource;
  category: string | null;
  externalReference: string | null;
  priceCategory: PriceCategory | null;
  /** Money as the backend's decimal string; `null` = no limit. */
  creditLimit: string | null;
  paymentTermsDays: number | null;
  convertedAt: string | null;
  notes: string | null;
  status: LifecycleStatus;
  version: number;
  /** Carried through an edit unchanged: assigning a salesperson needs the users screen (W-044). */
  assignedTo: string | null;
};

export function toCustomerDetail(view: CustomerView): CustomerDetail {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    legalName: view.legalName,
    bin: view.bin,
    phone: view.phone,
    stage: view.stage,
    source: view.source,
    category: view.category,
    externalReference: view.externalReference,
    priceCategory: view.priceCategory,
    creditLimit: view.creditLimit,
    paymentTermsDays: view.paymentTermsDays,
    convertedAt: view.convertedAt,
    notes: view.notes,
    status: view.status,
    version: view.version,
    assignedTo: view.assignedTo,
  };
}
