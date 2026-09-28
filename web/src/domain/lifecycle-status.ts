import type { components } from "@/generated/schema";
import type { StatusMeta } from "./status";

/** The master-data lifecycle shared by products, units, tax codes, suppliers, warehouses, roles… */
export type LifecycleStatus = components["schemas"]["ProductView"]["status"];

export const LIFECYCLE_STATUS = {
  ACTIVE: { label: "Active", tone: "success" },
  ARCHIVED: { label: "Archived", tone: "neutral" },
} as const satisfies Record<LifecycleStatus, StatusMeta>;
