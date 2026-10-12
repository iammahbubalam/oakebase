import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

export type OrganizationView = components["schemas"]["OrganizationView"];

/** One company as the administration list shows it. */
export type OrganizationRow = {
  id: string;
  code: string;
  name: string;
  legalName: string | null;
  baseCurrency: string;
  timezone: string;
  status: LifecycleStatus;
  version: number;
};

export function toOrganizationRow(view: OrganizationView): OrganizationRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    legalName: view.legalName,
    baseCurrency: view.baseCurrency,
    timezone: view.timezone,
    status: view.status,
    version: view.version,
  };
}

/** Active companies first, then by code. */
export function sortOrganizations(rows: readonly OrganizationRow[]): OrganizationRow[] {
  return [...rows].sort(
    (a, b) =>
      Number(a.status === "ARCHIVED") - Number(b.status === "ARCHIVED") || a.code.localeCompare(b.code),
  );
}
