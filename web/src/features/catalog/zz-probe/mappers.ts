import type { components } from "@/generated/schema";

/** One Category as the backend sends it — generated from the OpenAPI spec, never re-declared. */
export type CategoryView = components["schemas"]["CategoryView"];

/**
 * One Category as the Zz probe screen shows it. Derived here, once: components read rows, never
 * backend fields (rule A3). Add the columns the screen needs, each with a line in the test.
 */
export type CategoryRow = {
  id: string;
};

export function toCategoryRow(view: CategoryView): CategoryRow {
  return {
    id: view.id,
  };
}
