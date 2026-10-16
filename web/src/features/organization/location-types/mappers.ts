import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

export type LocationTypeView = components["schemas"]["LocationTypeView"];

/**
 * A kind of place as the business names it ("Shop", "Cold room"). Its capabilities are only the *starting* switches for a new place
 * of that kind; a place's own switches are what count (backend rule 20: nothing keys on a type's name).
 */
export type LocationTypeRow = {
  id: string;
  code: string;
  name: string;
  capabilities: readonly string[];
  /** Built in and shared by every company: read-only. */
  system: boolean;
  status: LifecycleStatus;
  version: number;
};

export function toLocationTypeRow(view: LocationTypeView): LocationTypeRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    capabilities: view.capabilities,
    system: view.organizationId === null,
    status: view.status,
    version: view.version,
  };
}

/** The company's own types first (they are the ones that can change), then the built-in ones; active before archived; then by name. */
export function sortLocationTypes(rows: readonly LocationTypeRow[]): LocationTypeRow[] {
  return [...rows].sort(
    (a, b) =>
      Number(a.status === "ARCHIVED") - Number(b.status === "ARCHIVED") ||
      Number(a.system) - Number(b.system) ||
      a.name.localeCompare(b.name),
  );
}
