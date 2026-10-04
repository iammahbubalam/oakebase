import type { StatusMeta } from "@/domain/status";
import type { components } from "@/generated/schema";

type CustomerView = components["schemas"]["CustomerView"];
export type CustomerStage = CustomerView["stage"];
export type CustomerSource = CustomerView["source"];
export type PriceCategory = NonNullable<CustomerView["priceCategory"]>;

/** The pipeline stage as a badge. A stage the backend adds is a type error until it has words. */
export const CUSTOMER_STAGE = {
  LEAD: { label: "Lead", tone: "info" },
  PROSPECT: { label: "Prospect", tone: "warning" },
  CUSTOMER: { label: "Customer", tone: "success" },
  INACTIVE: { label: "Inactive", tone: "neutral" },
} as const satisfies Record<CustomerStage, StatusMeta>;

export const CUSTOMER_SOURCE = {
  MANUAL: "Entered by hand",
  ECOMMERCE: "Online shop",
  REFERRAL: "Referral",
  WALK_IN: "Walk-in",
  CAMPAIGN: "Campaign",
  OTHER: "Other",
} as const satisfies Record<CustomerSource, string>;

/** Price lists: wholesale (bulk), shops (retail), and small loose sales (khuchra). */
export const PRICE_CATEGORY = {
  BULK: "Bulk (wholesale)",
  RETAIL: "Retail",
  KHUCHRA: "Khuchra (loose)",
} as const satisfies Record<PriceCategory, string>;

export type StageCommand = "qualify" | "convert" | "deactivate" | "reactivate";

/** The words on each command's button and in its confirmation toast. */
export const STAGE_COMMAND = {
  qualify: { label: "Qualify", done: "qualified — now a prospect" },
  convert: { label: "Convert to customer", done: "is now a customer" },
  deactivate: { label: "Deactivate", done: "deactivated" },
  reactivate: { label: "Reactivate", done: "reactivated — back to lead" },
} as const satisfies Record<StageCommand, { label: string; done: string }>;

/**
 * The stage commands legal from here — exactly the backend's transition table (`Customer.java`):
 * qualify LEAD → PROSPECT; convert LEAD/PROSPECT/INACTIVE → CUSTOMER; deactivate any → INACTIVE;
 * reactivate INACTIVE → LEAD. An archived customer changes no stage. Commands that would be no-ops
 * (convert a CUSTOMER, deactivate an INACTIVE) are not offered.
 */
export function stageCommands(stage: CustomerStage, archived: boolean): StageCommand[] {
  if (archived) return [];
  switch (stage) {
    case "LEAD":
      return ["qualify", "convert", "deactivate"];
    case "PROSPECT":
      return ["convert", "deactivate"];
    case "CUSTOMER":
      return ["deactivate"];
    case "INACTIVE":
      return ["reactivate", "convert"];
    default: {
      const unknown: never = stage;
      return unknown;
    }
  }
}

/** The stages a new customer may start at (the backend accepts any; INACTIVE as a start makes no sense). */
export const STARTING_STAGES = ["LEAD", "PROSPECT", "CUSTOMER"] as const satisfies readonly CustomerStage[];
