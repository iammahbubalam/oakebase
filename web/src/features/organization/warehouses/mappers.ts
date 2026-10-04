import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";
import type { StatusMeta } from "@/domain/status";

export type WarehouseView = components["schemas"]["WarehouseView"];
export type WarehouseType = WarehouseView["type"];

/** The business words for each warehouse type — a new backend type is a type error until named. */
export const WAREHOUSE_TYPES = {
  MAIN: { label: "Main warehouse", tone: "neutral" },
  RETAIL: { label: "Retail shop", tone: "neutral" },
  TRANSIT: { label: "In transit", tone: "info" },
  QUARANTINE: { label: "Quarantine", tone: "warning" },
  COLLECTION_POINT: { label: "Collection point", tone: "neutral" },
  PRODUCTION: { label: "Production", tone: "neutral" },
  PACKAGING: { label: "Packaging", tone: "neutral" },
  COLD_STORAGE: { label: "Cold storage", tone: "info" },
} as const satisfies Record<WarehouseType, StatusMeta>;

export type WarehouseRow = {
  id: string;
  code: string;
  name: string;
  type: WarehouseType;
  allowNegativeStock: boolean;
  status: LifecycleStatus;
  version: number;
};

export function toWarehouseRow(view: WarehouseView): WarehouseRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    type: view.type,
    allowNegativeStock: view.allowNegativeStock,
    status: view.status,
    version: view.version,
  };
}
