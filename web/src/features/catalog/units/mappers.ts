import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

/** One unit of measure as the backend sends it. Units are global — shared by every organization. */
export type UomView = components["schemas"]["UomView"];

export type UnitRow = { id: string; code: string; name: string; status: LifecycleStatus; version: number };

export function toUnitRow(view: UomView): UnitRow {
  return { id: view.id, code: view.code, name: view.name, status: view.status, version: view.version };
}
