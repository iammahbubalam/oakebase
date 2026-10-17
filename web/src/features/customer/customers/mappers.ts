import type { PickerOption } from "@/components/patterns/option-picker.client";
import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";
import type { CustomerSource, CustomerStage, PriceCategory } from "./stage";

/** One customer as the backend sends it — generated from the OpenAPI spec, never re-declared. */
export type CustomerView = components["schemas"]["CustomerView"];
export type CustomerAddressView = components["schemas"]["CustomerAddressView"];
export type CustomerContactView = components["schemas"]["CustomerContactView"];
export type CustomerInteractionView = components["schemas"]["CustomerInteractionView"];
export type AddressType = components["schemas"]["CreateCustomerAddressRequest"]["addressType"];
export type InteractionType = components["schemas"]["CreateCustomerInteractionRequest"]["interactionType"];

export const INTERACTION_TYPE_LABELS: Record<InteractionType, string> = {
  VISIT: "Visit",
  CALL: "Call",
  EMAIL: "Email",
  MEETING: "Meeting",
  OTHER: "Other",
};

export const ADDRESS_TYPE_LABELS: Record<AddressType, string> = {
  BILLING: "Billing",
  SHIPPING: "Shipping",
  REGISTERED: "Registered",
  OTHER: "Other",
};

/** A customer as a picker offers it: `Name (CODE)`; the code also selects it when typed whole. */
export function toCustomerOption(customer: Pick<CustomerView, "id" | "code" | "name">): PickerOption {
  return { id: customer.id, label: `${customer.name} (${customer.code})`, keys: [customer.code] };
}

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

export type CustomerAddressRow = {
  id: string;
  customerId: string;
  addressType: AddressType;
  address: components["schemas"]["Address"];
  formatted: string | null;
  isDefault: boolean;
  /** Where the address is on the map, when someone saved it. */
  point: components["schemas"]["GeoPointView"] | null;
  version: number;
};

export type CustomerContactRow = {
  id: string;
  customerId: string;
  name: string;
  designation: string | null;
  phone: string | null;
  email: string | null;
  primary: boolean;
  version: number;
};

export function formatCustomerAddress(
  address: components["schemas"]["Address"] | null | undefined,
): string | null {
  if (!address) return null;
  const parts = [address.line1, address.line2, address.city, address.district, address.postalCode].filter(
    (p): p is string => Boolean(p && p.trim()),
  );
  return parts.length ? parts.join(", ") : null;
}

export function toCustomerAddressRow(view: CustomerAddressView): CustomerAddressRow {
  return {
    id: view.id,
    customerId: view.customerId,
    addressType: view.addressType,
    address: view.address ?? {},
    formatted: formatCustomerAddress(view.address),
    isDefault: view.isDefault,
    point: view.point ?? null,
    version: view.version,
  };
}

export function toCustomerContactRow(view: CustomerContactView): CustomerContactRow {
  return {
    id: view.id,
    customerId: view.customerId,
    name: view.name,
    designation: view.designation,
    phone: view.phone,
    email: view.email,
    primary: view.primary,
    version: view.version,
  };
}

export type CustomerInteractionRow = {
  id: string;
  customerId: string;
  interactionType: InteractionType;
  occurredAt: string;
  notes: string | null;
  version: number;
};

export function toCustomerInteractionRow(view: CustomerInteractionView): CustomerInteractionRow {
  return {
    id: view.id,
    customerId: view.customerId,
    interactionType: view.interactionType,
    occurredAt: view.occurredAt,
    notes: view.notes,
    version: view.version,
  };
}
