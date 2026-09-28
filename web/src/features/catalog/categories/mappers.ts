import type { LifecycleStatus } from "@/domain/lifecycle-status";
import type { components } from "@/generated/schema";

/** One category as the backend sends it — generated from the OpenAPI spec, never re-declared. */
export type CategoryView = components["schemas"]["CategoryView"];

/** One category as the list shows it — plus the version its edit dialog sends back as If-Match. */
export type CategoryRow = {
  id: string;
  code: string;
  name: string;
  description: string | null;
  status: LifecycleStatus;
  version: number;
};

export function toCategoryRow(view: CategoryView): CategoryRow {
  return {
    id: view.id,
    code: view.code,
    name: view.name,
    description: view.description,
    status: view.status,
    version: view.version,
  };
}
